package local.beacon.tv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Single entry point for server data, with in-memory caching for the session. */
object Repo {
    const val USER_AGENT = "Beacon/0.2 (Android TV)"
    private const val EPG_TTL_MS = 5 * 60 * 1000L
    private const val CATALOG_TTL_MS = 12 * 60 * 60 * 1000L

    lateinit var prefs: Prefs
        private set

    private lateinit var cacheRoot: File
    private var disk: DiskCache? = null

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    var api: XtreamApi? = null
        private set

    private val categoryCache = ConcurrentHashMap<Kind, List<Category>>()
    private val streamCache = ConcurrentHashMap<String, List<Stream>>()
    private val epgCache = ConcurrentHashMap<String, Pair<Long, List<EpgEntry>>>()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = Prefs(context.applicationContext)
        cacheRoot = File(context.applicationContext.cacheDir, "catalog")
        rebuild()
    }

    private fun rebuild() {
        val credentials = prefs.credentials()
        // One folder per account, so another login never sees this one's lists.
        disk = credentials?.let { DiskCache(File(cacheRoot, (it.server + "\n" + it.username).hashCode().toString(16)), CATALOG_TTL_MS) }
        api = credentials?.let { runCatching { XtreamApi(it, http, USER_AGENT, disk) }.getOrNull() }
        categoryCache.clear()
        streamCache.clear()
        epgCache.clear()
    }

    /** Forgets every downloaded list, in memory and on disk, so the next screen fetches fresh ones. */
    fun clearCache() {
        disk?.clear()
        categoryCache.clear()
        streamCache.clear()
        epgCache.clear()
    }

    private fun requireApi(): XtreamApi = api ?: throw IOException("No server is set up yet")

    /** Checks a login against the server without saving it. Throws with a readable message on failure. */
    suspend fun verify(credentials: Credentials): Account = withContext(Dispatchers.IO) {
        XtreamApi(credentials, http, USER_AGENT).account()
    }

    fun saveCredentials(credentials: Credentials, account: Account? = null) {
        prefs.saveCredentials(credentials.copy(server = XtreamUrls.normalizeServer(credentials.server)))
        account?.formats?.takeIf { it.isNotEmpty() }?.let { prefs.allowedFormats = it }
        rebuild()
    }

    fun signOut() {
        prefs.signOut()
        rebuild()
    }

    suspend fun account(): Account = withContext(Dispatchers.IO) {
        requireApi().account().also { if (it.formats.isNotEmpty()) prefs.allowedFormats = it.formats }
    }

    /**
     * The live container to ask for first, and the one to fall back to (null when the
     * account allows only one). Asking for a format the account lacks fails with HTTP 4xx.
     */
    fun liveFormats(): Pair<String, String?> {
        val allowed = prefs.allowedFormats.filter { it == "ts" || it == "m3u8" }
        val wanted = prefs.liveExt
        val other = if (wanted == "ts") "m3u8" else "ts"
        return when {
            allowed.isEmpty() -> wanted to other
            wanted in allowed -> wanted to other.takeIf { it in allowed }
            else -> other to null
        }
    }

    suspend fun categories(kind: Kind): List<Category> = withContext(Dispatchers.IO) {
        categoryCache[kind] ?: requireApi().categories(kind).distinctBy { it.id }.also { categoryCache[kind] = it }
    }

    /** One category's streams, or every stream of [kind] when [categoryId] is null. */
    suspend fun streams(kind: Kind, categoryId: String?): List<Stream> = withContext(Dispatchers.IO) {
        val allKey = "${kind.name}/*"
        if (categoryId == null) {
            streamCache[allKey] ?: requireApi().streams(kind, null).distinctBy { it.id }.also { streamCache[allKey] = it }
        } else {
            val key = "${kind.name}/$categoryId"
            streamCache[key]
                ?: streamCache[allKey]?.filter { it.categoryId == categoryId }?.takeIf { it.isNotEmpty() }
                ?: requireApi().streams(kind, categoryId).distinctBy { it.id }.also { streamCache[key] = it }
        }
    }

    suspend fun seriesInfo(seriesId: String): SeriesInfo = withContext(Dispatchers.IO) {
        val info = requireApi().seriesInfo(seriesId)
        // List keys in the UI must be unique, and some panels repeat episode ids.
        info.copy(seasons = info.seasons.map { season -> season.copy(episodes = season.episodes.distinctBy { it.id }) })
    }

    /** Upcoming programmes for a live channel, soonest first. Cached for a few minutes. */
    suspend fun epg(streamId: String): List<EpgEntry> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        epgCache[streamId]?.takeIf { now - it.first < EPG_TTL_MS }?.second
            ?: requireApi().shortEpg(streamId).also { epgCache[streamId] = now to it }
    }
}

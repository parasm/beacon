package local.beacon.tv.data

import android.content.Context
import com.google.gson.Gson
import local.beacon.tv.BuildConfig

/** Everything the app remembers, kept in this device's private app storage. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("beacon", Context.MODE_PRIVATE)
    private val resume = context.getSharedPreferences("beacon_resume", Context.MODE_PRIVATE)
    private val gson = Gson()

    /** Saved login, or the one baked in at build time from iptv.properties. */
    fun credentials(): Credentials? {
        val server = sp.getString(KEY_SERVER, null).orEmpty()
        if (server.isNotBlank()) {
            return Credentials(server, sp.getString(KEY_USERNAME, null).orEmpty(), sp.getString(KEY_PASSWORD, null).orEmpty())
        }
        if (sp.getBoolean(KEY_SIGNED_OUT, false)) return null
        if (BuildConfig.DEFAULT_SERVER.isNotBlank() && BuildConfig.DEFAULT_USERNAME.isNotBlank()) {
            return Credentials(BuildConfig.DEFAULT_SERVER, BuildConfig.DEFAULT_USERNAME, BuildConfig.DEFAULT_PASSWORD)
        }
        return null
    }

    fun saveCredentials(c: Credentials) {
        sp.edit()
            .putString(KEY_SERVER, c.server)
            .putString(KEY_USERNAME, c.username)
            .putString(KEY_PASSWORD, c.password)
            .remove(KEY_SIGNED_OUT)
            .remove(KEY_FORMATS)
            .apply()
    }

    fun signOut() {
        sp.edit()
            .remove(KEY_SERVER)
            .remove(KEY_USERNAME)
            .remove(KEY_PASSWORD)
            .putBoolean(KEY_SIGNED_OUT, true)
            .apply()
    }

    /** Preferred live container: "ts" or "m3u8". The player falls back to the other one on failure. */
    var liveExt: String
        get() = sp.getString(KEY_LIVE_EXT, "ts") ?: "ts"
        set(value) = sp.edit().putString(KEY_LIVE_EXT, value).apply()

    /** Live containers the account may request, as last reported by the server. */
    var allowedFormats: List<String>
        get() = sp.getString(KEY_FORMATS, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        set(value) = sp.edit().putString(KEY_FORMATS, value.joinToString(",")).apply()

    /** Regions the user switched off in "Choose regions". */
    fun hiddenGroups(kind: Kind): Set<String> = sp.getStringSet("hidden_${kind.name}", null)?.toSet().orEmpty()

    fun setHiddenGroups(kind: Kind, keys: Set<String>) = sp.edit().putStringSet("hidden_${kind.name}", keys).apply()

    /** The category that was open last, so each section reopens where it was left. */
    fun lastCategory(kind: Kind): String? = sp.getString("last_${kind.name}", null)

    fun setLastCategory(kind: Kind, id: String) = sp.edit().putString("last_${kind.name}", id).apply()

    fun favorites(kind: Kind): List<Stream> = readStreams("fav_${kind.name}")

    fun saveFavorites(kind: Kind, list: List<Stream>) = writeStreams("fav_${kind.name}", list)

    fun recents(): List<Stream> = readStreams(KEY_RECENTS)

    fun addRecent(stream: Stream) {
        val updated = (listOf(stream) + recents().filter { it.id != stream.id }).take(MAX_RECENTS)
        writeStreams(KEY_RECENTS, updated)
    }

    fun clearLibrary() {
        val editor = sp.edit().remove(KEY_RECENTS)
        Kind.entries.forEach { editor.remove("fav_${it.name}") }
        editor.apply()
        resume.edit().clear().apply()
    }

    fun getResume(key: String): Long = resume.getLong(key, 0L)

    fun setResume(key: String, positionMs: Long) {
        if (positionMs > 0) resume.edit().putLong(key, positionMs).apply() else resume.edit().remove(key).apply()
    }

    private fun readStreams(key: String): List<Stream> {
        val json = sp.getString(key, null) ?: return emptyList()
        return try {
            // Gson fills fields reflectively, so guard against nulls from older or damaged data.
            gson.fromJson(json, Array<Stream>::class.java)
                .orEmpty()
                .filter { it != null && (it.id as String?) != null && (it.name as String?) != null }
        } catch (e: RuntimeException) {
            emptyList()
        }
    }

    private fun writeStreams(key: String, list: List<Stream>) {
        sp.edit().putString(key, gson.toJson(list)).apply()
    }

    private companion object {
        const val KEY_SERVER = "server"
        const val KEY_USERNAME = "username"
        const val KEY_PASSWORD = "password"
        const val KEY_SIGNED_OUT = "signed_out"
        const val KEY_LIVE_EXT = "live_ext"
        const val KEY_FORMATS = "formats"
        const val KEY_RECENTS = "recents"
        const val MAX_RECENTS = 30
    }
}

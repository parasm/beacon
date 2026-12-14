package local.beacon.tv.data

import com.google.gson.stream.JsonReader
import com.google.gson.stream.MalformedJsonException
import java.io.EOFException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

object XtreamUrls {
    private val ENDPOINTS = setOf("player_api.php", "get.php", "xmltv.php", "panel_api.php")

    private fun parse(input: String): HttpUrl? {
        val text = input.trim()
        if (text.isEmpty()) return null
        return (if ("://" in text) text else "http://$text").toHttpUrlOrNull()
    }

    /** "example.com:8080/get.php?username=..." -> "http://example.com:8080" */
    fun normalizeServer(input: String): String {
        val url = parse(input) ?: return input.trim().trimEnd('/')
        val segments = url.pathSegments.filter { it.isNotEmpty() }.toMutableList()
        if (segments.isNotEmpty() && segments.last().lowercase() in ENDPOINTS) segments.removeAt(segments.lastIndex)
        val builder = HttpUrl.Builder().scheme(url.scheme).host(url.host).port(url.port)
        segments.forEach { builder.addPathSegment(it) }
        return builder.build().toString().trimEnd('/')
    }

    /** Pulls the login out of a pasted M3U (get.php) or player_api.php link, if it is one. */
    fun credentialsFromLink(link: String): Credentials? {
        val url = parse(link) ?: return null
        val username = url.queryParameter("username")?.takeIf { it.isNotEmpty() } ?: return null
        val password = url.queryParameter("password")?.takeIf { it.isNotEmpty() } ?: return null
        return Credentials(normalizeServer(link), username, password)
    }
}

class XtreamApi(
    val credentials: Credentials,
    private val http: OkHttpClient,
    private val userAgent: String,
    /** Where catalog replies are kept between runs; null fetches from the server every time. */
    private val cache: DiskCache? = null,
) {

    private val base: HttpUrl = XtreamUrls.normalizeServer(credentials.server).toHttpUrlOrNull()
        ?: throw IOException("That server address isn't a valid URL")

    private fun apiUrl(action: String?, vararg params: Pair<String, String>): HttpUrl {
        val builder = base.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", credentials.username)
            .addQueryParameter("password", credentials.password)
        if (action != null) builder.addQueryParameter("action", action)
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build()
    }

    private fun <T> open(url: HttpUrl, use: (okhttp3.ResponseBody) -> T): T {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The server answered with HTTP ${response.code}")
            return use(response.body ?: throw IOException("The server sent an empty reply"))
        }
    }

    private fun <T> readJson(source: java.io.Reader, parse: (JsonReader) -> T): T = try {
        parse(XtreamParser.reader(source))
    } catch (e: MalformedJsonException) {
        // An HTML error page or other non-JSON reply.
        throw IOException(UNREADABLE, e)
    } catch (e: EOFException) {
        throw IOException(UNREADABLE, e)
    } catch (e: IllegalStateException) {
        throw IOException(UNREADABLE, e)
    }

    private fun <T> get(url: HttpUrl, parse: (JsonReader) -> T): T =
        open(url) { body -> readJson(body.charStream(), parse) }

    /** Like [get], but served from the disk cache while that is fresh. Empty lists are never kept. */
    private fun <T> getList(url: HttpUrl, parse: (JsonReader) -> List<T>): List<T> {
        val disk = cache ?: return get(url, parse)
        return disk.get(
            key = url.toString(),
            download = { file -> open(url) { body -> file.outputStream().use { out -> body.byteStream().copyTo(out) } } },
            parse = { file -> file.bufferedReader().use { readJson(it, parse) } },
            keep = { it.isNotEmpty() },
        )
    }

    fun account(): Account = get(apiUrl(null)) { XtreamParser.account(it) }

    fun categories(kind: Kind): List<Category> =
        getList(apiUrl(kind.categoriesAction)) { XtreamParser.categories(it) }

    /** All streams of a kind, or only one category's when [categoryId] is given. */
    fun streams(kind: Kind, categoryId: String?): List<Stream> {
        val url = if (categoryId == null) apiUrl(kind.listAction) else apiUrl(kind.listAction, "category_id" to categoryId)
        return getList(url) { XtreamParser.streams(it, kind) }
    }

    fun seriesInfo(seriesId: String): SeriesInfo =
        get(apiUrl("get_series_info", "series_id" to seriesId)) { XtreamParser.seriesInfo(it) }

    fun shortEpg(streamId: String, limit: Int = 4): List<EpgEntry> =
        get(apiUrl("get_short_epg", "stream_id" to streamId, "limit" to limit.toString())) { XtreamParser.shortEpg(it) }

    private fun streamUrl(section: String, file: String): String = base.newBuilder()
        .addPathSegment(section)
        .addPathSegment(credentials.username)
        .addPathSegment(credentials.password)
        .addPathSegment(file)
        .build()
        .toString()

    /** [ext] is "ts" (MPEG-TS) or "m3u8" (HLS). */
    fun liveUrl(streamId: String, ext: String): String = streamUrl("live", "$streamId.$ext")

    fun movieUrl(streamId: String, ext: String?): String = streamUrl("movie", "$streamId.${ext ?: "mp4"}")

    fun episodeUrl(episodeId: String, ext: String?): String = streamUrl("series", "$episodeId.${ext ?: "mp4"}")

    private companion object {
        const val UNREADABLE = "The server sent a reply this app couldn't read"
    }
}

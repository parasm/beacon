package local.beacon.tv.data

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import okio.ByteString.Companion.decodeBase64
import java.io.IOException
import java.io.Reader
import java.util.TreeMap

class AuthException(message: String) : IOException(message)

/**
 * Streaming parsers for Xtream Codes "player_api.php" responses.
 *
 * Xtream panels are loose about types: ids arrive as numbers or strings, empty
 * objects arrive as `[]`, lists sometimes arrive as index-keyed objects. Every
 * reader here peeks at the token type instead of assuming it, and reads
 * element by element so a 50 MB movie list never has to sit in memory as text.
 */
object XtreamParser {

    fun reader(source: Reader): JsonReader = JsonReader(source).apply { isLenient = true }

    fun account(r: JsonReader): Account {
        var auth: String? = null
        var status: String? = null
        var expires: String? = null
        var max: String? = null
        var active: String? = null
        val formats = ArrayList<String>()
        var sawUserInfo = false

        if (r.peek() != JsonToken.BEGIN_OBJECT) throw IOException("This doesn't look like an Xtream server")
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() == "user_info" && r.peek() == JsonToken.BEGIN_OBJECT) {
                sawUserInfo = true
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "auth" -> auth = r.str()
                        "status" -> status = r.str()
                        "exp_date" -> expires = r.str()
                        "max_connections" -> max = r.str()
                        "active_cons" -> active = r.str()
                        "allowed_output_formats" -> r.forEachElement { r.str()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { formats += it } }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
            } else {
                r.skipValue()
            }
        }
        r.endObject()

        if (!sawUserInfo) throw IOException("This doesn't look like an Xtream server")
        if (auth == "0" || auth.equals("false", ignoreCase = true)) {
            throw AuthException("The server rejected that username or password")
        }
        return Account(
            status = status?.takeIf { it.isNotBlank() } ?: "Unknown",
            expiresAtSec = expires?.toLongOrNull()?.takeIf { it > 0 },
            maxConnections = max?.takeIf { it.isNotBlank() },
            activeConnections = active?.takeIf { it.isNotBlank() },
            formats = formats,
        )
    }

    fun categories(r: JsonReader): List<Category> {
        val out = ArrayList<Category>()
        r.forEachElement {
            if (r.peek() != JsonToken.BEGIN_OBJECT) {
                r.skipValue()
                return@forEachElement
            }
            var id: String? = null
            var name: String? = null
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "category_id" -> id = r.str()
                    "category_name" -> name = r.str()
                    else -> r.skipValue()
                }
            }
            r.endObject()
            val cleanId = id?.trim().orEmpty()
            if (cleanId.isNotEmpty()) out += Category(cleanId, name?.trim()?.takeIf { it.isNotEmpty() } ?: "Category $cleanId")
        }
        return out
    }

    fun streams(r: JsonReader, kind: Kind): List<Stream> {
        val out = ArrayList<Stream>()
        r.forEachElement {
            if (r.peek() != JsonToken.BEGIN_OBJECT) {
                r.skipValue()
                return@forEachElement
            }
            var streamId: String? = null
            var seriesId: String? = null
            var name: String? = null
            var streamIcon: String? = null
            var cover: String? = null
            var category: String? = null
            var ext: String? = null
            var num: String? = null
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "stream_id" -> streamId = r.str()
                    "series_id" -> seriesId = r.str()
                    "name" -> name = r.str()
                    "stream_icon" -> streamIcon = r.str()
                    "cover" -> cover = r.str()
                    "category_id" -> category = r.str()
                    "container_extension" -> ext = r.str()
                    "num" -> num = r.str()
                    else -> r.skipValue()
                }
            }
            r.endObject()
            val id = (if (kind == Kind.SERIES) seriesId else streamId)?.trim().orEmpty()
            if (id.isNotEmpty()) {
                val icon = if (kind == Kind.SERIES) cover ?: streamIcon else streamIcon ?: cover
                val cleanName = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled"
                val divider = if (kind == Kind.LIVE) Groups.separatorTitle(cleanName) else null
                // A divider with no title carries nothing worth showing.
                if (divider != null && divider.isEmpty()) return@forEachElement
                out += Stream(
                    id = id,
                    name = divider ?: cleanName,
                    icon = icon?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) },
                    categoryId = category?.trim()?.takeIf { it.isNotEmpty() },
                    ext = ext?.trim()?.takeIf { it.isNotEmpty() },
                    num = num?.toIntOrNull() ?: 0,
                    header = divider != null,
                )
            }
        }
        return out
    }

    fun seriesInfo(r: JsonReader): SeriesInfo {
        var plot: String? = null
        var cover: String? = null
        val bySeason = TreeMap<Int, MutableList<Episode>>()

        if (r.peek() != JsonToken.BEGIN_OBJECT) {
            r.skipValue()
            return SeriesInfo(null, null, emptyList())
        }
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "info" -> if (r.peek() == JsonToken.BEGIN_OBJECT) {
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "plot" -> plot = r.str()
                            "cover" -> cover = r.str()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                } else {
                    r.skipValue()
                }

                // Usually {"1": [episodes], "2": [...]}, but some panels send [[episodes], [...]].
                "episodes" -> when (r.peek()) {
                    JsonToken.BEGIN_OBJECT -> {
                        r.beginObject()
                        while (r.hasNext()) {
                            val key = r.nextName().trim().toIntOrNull()
                            readEpisodes(r, key ?: (bySeason.size + 1), bySeason)
                        }
                        r.endObject()
                    }

                    JsonToken.BEGIN_ARRAY -> {
                        r.beginArray()
                        var position = 0
                        while (r.hasNext()) {
                            position++
                            readEpisodes(r, position, bySeason)
                        }
                        r.endArray()
                    }

                    else -> r.skipValue()
                }

                else -> r.skipValue()
            }
        }
        r.endObject()

        val seasons = bySeason.map { (number, episodes) ->
            Season(number, episodes.sortedBy { it.number })
        }
        return SeriesInfo(
            plot = plot?.trim()?.takeIf { it.isNotEmpty() },
            cover = cover?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) },
            seasons = seasons,
        )
    }

    private fun readEpisodes(r: JsonReader, fallbackSeason: Int, into: MutableMap<Int, MutableList<Episode>>) {
        r.forEachElement {
            if (r.peek() != JsonToken.BEGIN_OBJECT) {
                r.skipValue()
                return@forEachElement
            }
            var id: String? = null
            var title: String? = null
            var number: String? = null
            var season: String? = null
            var ext: String? = null
            var plot: String? = null
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "id" -> id = r.str()
                    "title" -> title = r.str()
                    "episode_num" -> number = r.str()
                    "season" -> season = r.str()
                    "container_extension" -> ext = r.str()
                    "info" -> if (r.peek() == JsonToken.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            if (r.nextName() == "plot") plot = r.str() else r.skipValue()
                        }
                        r.endObject()
                    } else {
                        r.skipValue()
                    }

                    else -> r.skipValue()
                }
            }
            r.endObject()
            val cleanId = id?.trim().orEmpty()
            if (cleanId.isNotEmpty()) {
                val seasonNumber = season?.trim()?.toIntOrNull() ?: fallbackSeason
                val list = into.getOrPut(seasonNumber) { ArrayList() }
                val episodeNumber = number?.trim()?.toIntOrNull() ?: (list.size + 1)
                list += Episode(
                    id = cleanId,
                    title = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Episode $episodeNumber",
                    season = seasonNumber,
                    number = episodeNumber,
                    ext = ext?.trim()?.takeIf { it.isNotEmpty() },
                    plot = plot?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        }
    }

    fun shortEpg(r: JsonReader): List<EpgEntry> {
        val out = ArrayList<EpgEntry>()
        if (r.peek() != JsonToken.BEGIN_OBJECT) {
            r.skipValue()
            return out
        }
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() != "epg_listings") {
                r.skipValue()
                continue
            }
            r.forEachElement {
                if (r.peek() != JsonToken.BEGIN_OBJECT) {
                    r.skipValue()
                    return@forEachElement
                }
                var title: String? = null
                var description: String? = null
                var start: String? = null
                var stop: String? = null
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "title" -> title = r.str()
                        "description" -> description = r.str()
                        "start_timestamp" -> start = r.str()
                        "stop_timestamp" -> stop = r.str()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                val startSec = start?.trim()?.toLongOrNull() ?: 0L
                val stopSec = stop?.trim()?.toLongOrNull() ?: 0L
                val decodedTitle = decodeText(title)
                if (startSec > 0 && stopSec > startSec && decodedTitle.isNotEmpty()) {
                    out += EpgEntry(decodedTitle, decodeText(description), startSec * 1000, stopSec * 1000)
                }
            }
        }
        r.endObject()
        return out.sortedBy { it.startMs }
    }

    /** EPG text is base64 on real panels; fall back to the raw text if it clearly isn't. */
    internal fun decodeText(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        val decoded = text.decodeBase64()?.utf8() ?: return text
        return if (decoded.contains('�')) text else decoded.trim()
    }

    /** Reads a scalar of any type as a string; skips containers. */
    private fun JsonReader.str(): String? = when (peek()) {
        JsonToken.NULL -> {
            nextNull()
            null
        }

        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        else -> {
            skipValue()
            null
        }
    }

    /** Visits each element of an array, or each value of an index-keyed object. */
    private inline fun JsonReader.forEachElement(block: () -> Unit) {
        when (peek()) {
            JsonToken.BEGIN_ARRAY -> {
                beginArray()
                while (hasNext()) block()
                endArray()
            }

            JsonToken.BEGIN_OBJECT -> {
                beginObject()
                while (hasNext()) {
                    nextName()
                    block()
                }
                endObject()
            }

            else -> skipValue()
        }
    }
}

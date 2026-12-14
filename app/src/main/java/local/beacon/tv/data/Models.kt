package local.beacon.tv.data

/** The three content sections an Xtream server exposes. */
enum class Kind(val label: String, val categoriesAction: String, val listAction: String) {
    LIVE("Live TV", "get_live_categories", "get_live_streams"),
    VOD("Movies", "get_vod_categories", "get_vod_streams"),
    SERIES("Series", "get_series_categories", "get_series"),
}

data class Category(val id: String, val name: String)

/**
 * A live channel, a movie, or a series (for a series, [id] is the series id).
 * [header] marks a provider's divider row ("##### NEWS #####"): shown as a section title, never played.
 */
data class Stream(
    val id: String,
    val name: String,
    val icon: String? = null,
    val categoryId: String? = null,
    val ext: String? = null,
    val num: Int = 0,
    val header: Boolean = false,
)

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val number: Int,
    val ext: String?,
    val plot: String? = null,
)

data class Season(val number: Int, val episodes: List<Episode>)

data class SeriesInfo(val plot: String?, val cover: String?, val seasons: List<Season>)

data class EpgEntry(val title: String, val description: String, val startMs: Long, val endMs: Long)

data class Account(
    val status: String,
    val expiresAtSec: Long?,
    val maxConnections: String?,
    val activeConnections: String?,
    /** Live containers this account may request, e.g. ["m3u8", "ts"]. Empty when the server doesn't say. */
    val formats: List<String> = emptyList(),
)

data class Credentials(val server: String, val username: String, val password: String)

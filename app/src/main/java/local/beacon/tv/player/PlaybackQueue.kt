package local.beacon.tv.player

import android.content.Context
import android.content.Intent
import local.beacon.tv.data.Episode
import local.beacon.tv.data.Groups
import local.beacon.tv.data.Repo
import local.beacon.tv.data.Stream

/**
 * One playable thing. [url] builds the address on demand; for live channels
 * `alt = true` gives the other container format (HLS instead of MPEG-TS or vice versa).
 */
class PlayItem(
    val title: String,
    val live: Boolean,
    val number: Int = 0,
    val source: Stream? = null,
    val resumeKey: String? = null,
    val hasAlt: Boolean = false,
    val url: (alt: Boolean) -> String,
)

/** Hands the list being played to [PlayerActivity]; too big to pass through an Intent. */
object PlaybackQueue {
    var items: List<PlayItem> = emptyList()
    var index: Int = 0

    /** Set once the alternate live format has proven to work, so later channels start with it. */
    var preferAlt: Boolean = false
}

object Launch {
    fun live(context: Context, channels: List<Stream>, index: Int) {
        val api = Repo.api ?: return
        val (preferred, other) = Repo.liveFormats()
        val items = channels.mapIndexed { position, channel ->
            PlayItem(
                title = Groups.channelName(channel.name),
                live = true,
                number = if (channel.num > 0) channel.num else position + 1,
                source = channel,
                hasAlt = other != null,
                url = { alt -> api.liveUrl(channel.id, if (alt && other != null) other else preferred) },
            )
        }
        start(context, items, index)
    }

    fun movie(context: Context, movie: Stream) {
        val api = Repo.api ?: return
        val item = PlayItem(
            title = movie.name,
            live = false,
            resumeKey = "movie-${movie.id}",
            url = { api.movieUrl(movie.id, movie.ext) },
        )
        start(context, listOf(item), 0)
    }

    /** Plays [episodes] starting at [index]; the player continues with the next one when each ends. */
    fun episodes(context: Context, series: Stream, episodes: List<Episode>, index: Int) {
        val api = Repo.api ?: return
        val items = episodes.map { episode ->
            PlayItem(
                title = "${series.name}  ·  S${episode.season} E${episode.number}  ·  ${episode.title}",
                live = false,
                resumeKey = "episode-${episode.id}",
                url = { api.episodeUrl(episode.id, episode.ext) },
            )
        }
        start(context, items, index)
    }

    private fun start(context: Context, items: List<PlayItem>, index: Int) {
        if (items.isEmpty()) return
        PlaybackQueue.items = items
        PlaybackQueue.index = index.coerceIn(0, items.lastIndex)
        context.startActivity(Intent(context, PlayerActivity::class.java))
    }
}

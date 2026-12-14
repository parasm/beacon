package local.beacon.tv.player

import android.graphics.Color
import androidx.compose.ui.platform.ComposeView
import local.beacon.tv.ui.BeaconTheme
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import local.beacon.tv.data.Repo

/**
 * Full-screen playback.
 *
 * Live TV: Up / Down (or CH+ / CH-) changes channel, OK shows what's on, and
 * Left slides in the channel list so you can jump without leaving the picture.
 * A live stream that fails, or that shows no picture for a while, is retried in the
 * other container format and then reconnected with a growing delay, because live
 * sources drop routinely and some only decode cleanly in one of the two formats.
 *
 * Movies and episodes: the standard transport controls appear on any key,
 * the position is remembered, and the next episode starts automatically.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private val ui = OverlayState()

    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var guideJob: Job? = null

    private var items: List<PlayItem> = emptyList()
    private var index = 0
    private var usingAlt = false
    private var triedOtherFormat = false
    private var switchedForStall = false
    private var retries = 0

    private val hideInfo = Runnable { ui.infoVisible = false }
    private val stallCheck = Runnable { onStalled() }
    private val reconnect = Runnable {
        // A fresh request each time: the provider hands out a new stream address per connection.
        items.getOrNull(index)?.let { load(it, 0) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(applicationContext)
        items = PlaybackQueue.items
        if (items.isEmpty()) {
            // The process was restarted and the queue is gone; go back to the browser.
            finish()
            return
        }
        index = (savedInstanceState?.getInt(STATE_INDEX) ?: PlaybackQueue.index).coerceIn(0, items.lastIndex)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView = PlayerView(this).apply {
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            setShowSubtitleButton(true)
            controllerShowTimeoutMs = 4000
            keepScreenOn = true
        }
        root.addView(playerView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Channel banner, channel list and status messages are drawn over the video.
        val overlay = ComposeView(this).apply {
            isFocusable = false
            setContent { BeaconTheme { PlayerOverlay(ui, items) } }
        }
        root.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        if (items.isEmpty()) return
        val created = buildPlayer()
        player = created
        playerView.player = created
        playerView.requestFocus()
        start(index)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
        guideJob?.cancel()
        saveResumePosition()
        if (::playerView.isInitialized) playerView.player = null
        player?.release()
        player = null
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_INDEX, index)
    }

    private fun buildPlayer(): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Repo.USER_AGENT)
            .setAllowCrossProtocolRedirects(true) // providers often redirect to a different host or scheme
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val extractors = DefaultExtractorsFactory()
            // Lets broadcast-style transport streams start without waiting for a clean keyframe.
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
            )
            .setConstantBitrateSeekingEnabled(true)
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        val audio = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        // A 4xx answer (wrong format, not found, connection limit) won't fix itself within
        // the player's built-in quick retries. Failing at once lets onPlayerError switch
        // format or reconnect on its own schedule instead of stalling for several seconds.
        val errorPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val http4xx = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)
                    ?.responseCode in 400..499
                return if (http4xx) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
            }
        }

        return ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http), extractors)
                    .setLoadErrorHandlingPolicy(errorPolicy),
            )
            .setAudioAttributes(audio, true)
            .build()
            .also {
                it.addListener(listener)
                // Playback states, track formats and errors go to logcat (tag "EventLogger") for troubleshooting.
                it.addAnalyticsListener(EventLogger())
            }
    }

    /** Begins playing the queue item at [position]. */
    private fun start(position: Int) {
        index = position
        PlaybackQueue.index = position
        val item = items[position]
        triedOtherFormat = false
        switchedForStall = false
        retries = 0
        usingAlt = item.hasAlt && PlaybackQueue.preferAlt
        handler.removeCallbacks(reconnect)
        handler.removeCallbacks(stallCheck)
        ui.message = null
        ui.index = position
        playerView.useController = !item.live

        val resumeAt = if (!item.live && item.resumeKey != null) Repo.prefs.getResume(item.resumeKey) else 0L
        load(item, resumeAt)

        if (item.live) item.source?.let { Repo.prefs.addRecent(it) }
        showInfo(item, if (resumeAt > 0) "Resuming from ${formatPosition(resumeAt)}" else null)
    }

    private fun load(item: PlayItem, startAtMs: Long) {
        val current = player ?: return
        val mediaItem = MediaItem.fromUri(item.url(usingAlt))
        if (startAtMs > 0) current.setMediaItem(mediaItem, startAtMs) else current.setMediaItem(mediaItem)
        current.prepare()
        current.playWhenReady = true
        watchForStall(item)
    }

    /** Arms the no-picture timer for a live channel; reaching READY disarms it. */
    private fun watchForStall(item: PlayItem) {
        handler.removeCallbacks(stallCheck)
        if (item.live) handler.postDelayed(stallCheck, STALL_MS)
    }

    /**
     * The channel has been buffering for a long time without an error. Some streams never
     * give certain decoders a clean starting frame in one format but play in the other.
     */
    private fun onStalled() {
        val current = player ?: return
        val item = items.getOrNull(index) ?: return
        if (!item.live || current.playbackState != Player.STATE_BUFFERING) return
        if (item.hasAlt && !triedOtherFormat) {
            triedOtherFormat = true
            switchedForStall = true
            usingAlt = !usingAlt
            load(item, 0)
        } else {
            // One fresh connection is worth a try; a channel that still shows nothing is down.
            retries = maxOf(retries, MAX_RETRIES - 1)
            scheduleReconnect("No picture is arriving")
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val item = items.getOrNull(index) ?: return
            when (playbackState) {
                Player.STATE_READY -> {
                    retries = 0
                    ui.message = null
                    handler.removeCallbacks(stallCheck)
                    // A format that fixed an outright error is kept for the next channels; one that
                    // only un-stuck this channel is not, since most channels start faster on the first.
                    if (item.live && item.hasAlt && !switchedForStall) PlaybackQueue.preferAlt = usingAlt
                }

                // Covers a channel that freezes mid-programme as well as one that never starts.
                Player.STATE_BUFFERING -> watchForStall(item)

                Player.STATE_ENDED -> if (item.live) {
                    scheduleReconnect("The stream ended")
                } else {
                    item.resumeKey?.let { Repo.prefs.setResume(it, 0) }
                    if (index < items.lastIndex) start(index + 1) else finish()
                }

                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = items.getOrNull(index) ?: return
            if (!item.live) {
                showMessage("This title can't be played\n${error.errorCodeName}\nPress Back to return")
                return
            }
            if (item.hasAlt && !triedOtherFormat) {
                triedOtherFormat = true
                usingAlt = !usingAlt
                load(item, 0)
                return
            }
            scheduleReconnect(error.errorCodeName)
        }
    }

    private fun scheduleReconnect(reason: String) {
        if (retries >= MAX_RETRIES) {
            showMessage("This channel isn't available right now\n$reason\nUp / Down for another channel, Back to exit")
            return
        }
        retries++
        showMessage("Reconnecting…")
        handler.removeCallbacks(reconnect)
        handler.postDelayed(reconnect, 1000L * retries)
    }

    private fun showMessage(text: String) {
        ui.message = text
    }

    private fun showInfo(item: PlayItem, extraLine: String? = null) {
        ui.extra = extraLine
        ui.guide = emptyList()
        ui.infoVisible = true
        handler.removeCallbacks(hideInfo)
        handler.postDelayed(hideInfo, INFO_VISIBLE_MS)

        guideJob?.cancel()
        val channelId = item.source?.id?.takeIf { item.live } ?: return
        guideJob = scope.launch {
            val guide = try {
                Repo.epg(channelId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (items.getOrNull(index) === item) ui.guide = guide
        }
    }

    private fun hideInfoNow() {
        handler.removeCallbacks(hideInfo)
        ui.infoVisible = false
    }

    private fun openList() {
        hideInfoNow()
        ui.cursor = index
        ui.listVisible = true
    }

    private fun moveCursor(delta: Int) {
        if (items.isEmpty()) return
        ui.cursor = when {
            // A single step wraps around; a page jump stops at the ends.
            delta == 1 || delta == -1 -> (ui.cursor + delta + items.size) % items.size
            else -> (ui.cursor + delta).coerceIn(0, items.lastIndex)
        }
    }

    private fun saveResumePosition() {
        val current = player ?: return
        val item = items.getOrNull(index) ?: return
        val key = item.resumeKey ?: return
        if (item.live) return
        val duration = current.duration
        val position = current.currentPosition
        if (duration == C.TIME_UNSET || duration <= 0) return
        // Don't resume from the opening minute or the closing credits.
        Repo.prefs.setResume(key, if (position > 60_000 && position < duration * 0.95) position else 0)
    }

    private fun formatPosition(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
    }

    private fun zap(delta: Int) {
        if (items.size < 2) return
        start((index + delta + items.size) % items.size)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val item = items.getOrNull(index) ?: return super.dispatchKeyEvent(event)
        if (!item.live) {
            if (!::playerView.isInitialized) return super.dispatchKeyEvent(event)
            // Back closes the on-screen controls first; a second Back leaves the film.
            if (event.keyCode == KeyEvent.KEYCODE_BACK && playerView.isControllerFullyVisible) {
                if (event.action == KeyEvent.ACTION_UP) playerView.hideController()
                return true
            }
            // Let the player's own transport controls handle the remote first.
            return playerView.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)
        }

        val down = event.action == KeyEvent.ACTION_DOWN
        val firstPress = down && event.repeatCount == 0

        if (ui.listVisible) {
            when (event.keyCode) {
                // Holding Up / Down runs through the list.
                KeyEvent.KEYCODE_DPAD_DOWN -> if (down) moveCursor(1)
                KeyEvent.KEYCODE_DPAD_UP -> if (down) moveCursor(-1)
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                    if (down) moveCursor(LIST_PAGE)

                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MEDIA_REWIND ->
                    if (down) moveCursor(-LIST_PAGE)

                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (firstPress) {
                    val pick = ui.cursor
                    ui.listVisible = false
                    if (pick != index) start(pick) else showInfo(item)
                }

                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MENU ->
                    if (event.action == KeyEvent.ACTION_UP) ui.listVisible = false

                KeyEvent.KEYCODE_DPAD_LEFT -> Unit
                else -> return super.dispatchKeyEvent(event)
            }
            return true
        }

        when (event.keyCode) {
            // Down moves to the next channel in the list you came from, Up to the previous one.
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (firstPress) zap(1)
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (firstPress) zap(-1)
                return true
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_INFO -> {
                if (firstPress) {
                    if (ui.infoVisible) hideInfoNow() else showInfo(item)
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MENU -> {
                if (firstPress) openList()
                return true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> return true

            // Back puts the banner away first; a second Back leaves the channel.
            KeyEvent.KEYCODE_BACK -> if (ui.infoVisible) {
                if (event.action == KeyEvent.ACTION_UP) hideInfoNow()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val STATE_INDEX = "index"
        const val MAX_RETRIES = 6
        const val INFO_VISIBLE_MS = 6000L
        const val LIST_PAGE = 8
        const val STALL_MS = 8_000L
    }
}

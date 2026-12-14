package local.beacon.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import local.beacon.tv.data.EpgEntry
import local.beacon.tv.ui.ChannelLogo
import local.beacon.tv.ui.Palette
import local.beacon.tv.ui.ProgressLine
import local.beacon.tv.ui.Shapes
import java.util.Date

/**
 * What the player draws over the video. [PlayerActivity] owns the remote and writes
 * these values; the overlay only renders them, so no focus has to move between the
 * video view and Compose.
 */
class OverlayState {
    /** Position in the queue of what is playing. */
    var index by mutableIntStateOf(0)

    /** The banner with the title and, for live TV, what's on now and next. */
    var infoVisible by mutableStateOf(false)
    var extra by mutableStateOf<String?>(null)
    var guide by mutableStateOf<List<EpgEntry>>(emptyList())

    /** The slide-in channel list and the row its highlight is on. */
    var listVisible by mutableStateOf(false)
    var cursor by mutableIntStateOf(0)

    /** "Reconnecting…" and similar; null when all is well. */
    var message by mutableStateOf<String?>(null)
}

@Composable
fun PlayerOverlay(ui: OverlayState, items: List<PlayItem>) {
    val item = items.getOrNull(ui.index)
    Box(Modifier.fillMaxSize()) {
        if (item != null && item.live) {
            AnimatedVisibility(
                visible = ui.infoVisible && !ui.listVisible,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) { LiveBanner(item, ui.guide) }

            AnimatedVisibility(
                visible = ui.listVisible,
                enter = fadeIn() + slideInHorizontally { -it / 2 },
                exit = fadeOut() + slideOutHorizontally { -it / 2 },
                modifier = Modifier.align(Alignment.CenterStart),
            ) { ChannelList(items, playing = ui.index, cursor = ui.cursor) }
        } else if (item != null) {
            AnimatedVisibility(
                visible = ui.infoVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopStart),
            ) { TitleChip(item.title, ui.extra) }
        }

        ui.message?.let { Message(it) }
    }
}

/** The bottom banner for a live channel: logo, name, and the programme with its progress. */
@Composable
private fun LiveBanner(item: PlayItem, guide: List<EpgEntry>) {
    val context = LocalContext.current
    val timeFormat = remember { android.text.format.DateFormat.getTimeFormat(context) }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    val current = guide.firstOrNull { it.startMs <= now && now < it.endMs }
    val next = guide.firstOrNull { it.startMs >= (current?.endMs ?: now) }

    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000), Color(0xF2000000))))
            .padding(start = 48.dp, end = 48.dp, top = 70.dp, bottom = 34.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            item.source?.let { channel ->
                Box(
                    Modifier
                        .size(width = 124.dp, height = 78.dp)
                        .clip(Shapes.Card)
                        .background(Color(0x33FFFFFF))
                        .border(1.dp, Palette.Outline, Shapes.Card)
                        .padding(12.dp),
                ) { ChannelLogo(channel, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.title,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        "LIVE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = Color.White,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .background(Palette.Live, Shapes.Pill)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (current != null) {
                    Text(
                        current.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 7.dp)) {
                        Text(timeFormat.format(Date(current.startMs)), fontSize = 12.sp, color = Palette.Dim)
                        ProgressLine(
                            fraction = (now - current.startMs).toFloat() / (current.endMs - current.startMs),
                            modifier = Modifier.padding(horizontal = 10.dp).width(300.dp),
                        )
                        Text(timeFormat.format(Date(current.endMs)), fontSize = 12.sp, color = Palette.Dim)
                    }
                }
                if (next != null) {
                    Text(
                        "Next   ${timeFormat.format(Date(next.startMs))}   ${next.title}",
                        fontSize = 13.sp,
                        color = Palette.Dim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 24.dp)) {
                Text(timeFormat.format(Date(now)), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "◀ Channels      ▲▼ Change",
                    fontSize = 11.sp,
                    color = Palette.Faint,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** The channel list that slides over the left of the picture. */
@Composable
private fun ChannelList(items: List<PlayItem>, playing: Int, cursor: Int) {
    val state = rememberLazyListState()

    // Keeps the highlighted row a few rows from the top while the remote runs through the list.
    LaunchedEffect(cursor) { state.scrollToItem((cursor - 4).coerceAtLeast(0)) }

    Box(
        Modifier
            .fillMaxHeight()
            .width(380.dp)
            .background(Brush.horizontalGradient(listOf(Color(0xF2000000), Color(0xD9000000), Color.Transparent)))
            .padding(start = 26.dp, top = 22.dp, bottom = 22.dp, end = 44.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(Shapes.Panel)
                .background(Palette.Scrim)
                .border(1.dp, Palette.Outline, Shapes.Panel),
        ) {
            Text(
                "CHANNELS",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Palette.Faint,
                modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp),
            )
            LazyColumn(
                state = state,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(items) { index, item ->
                    val highlighted = index == cursor
                    val background = when {
                        highlighted -> Palette.Focus
                        index == playing -> Palette.Selected
                        else -> Color.Transparent
                    }
                    val color = if (highlighted) Palette.OnFocus else Palette.Text
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.5.dp)
                            .background(background, Shapes.Row)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        item.source?.let { ChannelLogo(it, Modifier.size(width = 46.dp, height = 28.dp)) }
                        Text(
                            item.title,
                            fontSize = 15.sp,
                            fontWeight = if (highlighted || index == playing) FontWeight.SemiBold else FontWeight.Normal,
                            color = color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 12.dp),
                        )
                        if (index == playing) {
                            Text("●", fontSize = 9.sp, color = Palette.Live, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The title shown briefly when a movie or episode starts. */
@Composable
private fun TitleChip(title: String, extra: String?) {
    Column(
        Modifier
            .padding(start = 40.dp, top = 28.dp, end = 40.dp)
            .clip(Shapes.Card)
            .background(Palette.Scrim)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        extra?.let { Text(it, fontSize = 13.sp, color = Palette.Dim, modifier = Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun BoxScope.Message(text: String) {
    Text(
        text,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .align(Alignment.Center)
            .clip(Shapes.Card)
            .background(Palette.Scrim)
            .padding(horizontal = 26.dp, vertical = 16.dp),
    )
}

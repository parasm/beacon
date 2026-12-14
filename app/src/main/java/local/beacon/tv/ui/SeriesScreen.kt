package local.beacon.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import local.beacon.tv.data.Repo
import local.beacon.tv.data.SeriesInfo
import local.beacon.tv.data.Stream
import local.beacon.tv.player.Launch

@Composable
fun SeriesScreen(series: Stream, @Suppress("UNUSED_PARAMETER") nav: Nav) {
    val context = LocalContext.current
    var info by remember { mutableStateOf<Load<SeriesInfo>>(Load.Loading) }
    var seasonIndex by rememberSaveable { mutableIntStateOf(0) }
    val firstEpisode = remember { FocusRequester() }

    LaunchedEffect(series.id) {
        val loaded = load { Repo.seriesInfo(series.id) }
        info = loaded
        if (loaded is Load.Ready && loaded.value.seasons.isNotEmpty()) {
            withFrameNanos { }
            runCatching { firstEpisode.requestFocus() }
        }
    }

    val details = (info as? Load.Ready)?.value

    Row(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        Column(Modifier.width(230.dp).fillMaxHeight()) {
            AsyncImage(
                model = details?.cover ?: series.icon,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(Shapes.Card)
                    .background(Palette.Raised),
            )
            Text(
                series.name,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp),
            )
            details?.plot?.let {
                Text(
                    it,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = Palette.Dim,
                    maxLines = 7,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        Spacer(Modifier.width(28.dp))

        Column(Modifier.weight(1f).fillMaxHeight()) {
            when (val state = info) {
                Load.Loading -> Text("Loading episodes…", color = Palette.Dim, fontSize = 16.sp)
                is Load.Failed -> Text(state.message, color = Palette.Error, fontSize = 16.sp)
                is Load.Ready -> {
                    val seasons = state.value.seasons
                    if (seasons.isEmpty()) {
                        Text("The server lists no episodes for this series.", color = Palette.Dim, fontSize = 16.sp)
                    } else {
                        val current = seasonIndex.coerceIn(seasons.indices)
                        val season = seasons[current]
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(seasons, key = { _, s -> s.number }) { index, s ->
                                Pressable(onClick = { seasonIndex = index }, selected = index == current, shape = Shapes.Pill) {
                                    Text(
                                        "Season ${s.number}",
                                        fontSize = 15.sp,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                            itemsIndexed(season.episodes, key = { _, e -> e.id }) { index, episode ->
                                Pressable(
                                    onClick = { Launch.episodes(context, series, season.episodes, index) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .then(if (index == 0) Modifier.focusRequester(firstEpisode) else Modifier),
                                ) {
                                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Text(
                                            "E" + episode.number.toString().padStart(2, '0'),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.width(56.dp),
                                        )
                                        Text(
                                            episode.title,
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package local.beacon.tv.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import local.beacon.tv.data.Category
import local.beacon.tv.data.EpgEntry
import local.beacon.tv.data.Group
import local.beacon.tv.data.Groups
import local.beacon.tv.data.Kind
import local.beacon.tv.data.Repo
import local.beacon.tv.data.Stream
import local.beacon.tv.player.Launch
import java.util.Date

private const val FAVORITES = "@favorites"
private const val RECENT = "@recent"
private const val SEARCH = "@search"
private const val EDIT = "@edit"
private const val BACK = "@back"

/** One row of the sidebar. */
private sealed class Side(val key: String) {
    /** Does something when pressed: search, leave a region, edit the region list. */
    class Action(key: String, val label: String) : Side(key)

    /** Shows its channels or titles on the right, also when merely focused for a moment. */
    class Pick(key: String, val label: String) : Side(key)

    /** A region; pressing it lists the categories inside. */
    class Region(val group: Group) : Side("g:" + group.key)

    class Label(key: String, val text: String) : Side(key)
}

/** The name shown for a stream: live channels lose their "US| " style prefix. */
fun Stream.displayName(kind: Kind): String = if (kind == Kind.LIVE) Groups.channelName(name) else name

/**
 * One section of the app: a glass sidebar of regions and categories on the left, and
 * that category's channels, movies or series on the right.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BrowseScreen(kind: Kind, nav: Nav, takeFocus: Boolean) {
    val context = LocalContext.current
    var categories by remember { mutableStateOf<Load<List<Category>>>(Load.Loading) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var openGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedPick by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<Load<List<Stream>>>(Load.Loading) }
    var restoreId by rememberSaveable { mutableStateOf<String?>(null) }
    var focusKey by remember { mutableStateOf<String?>(null) }
    var focusedStream by remember { mutableStateOf<Stream?>(null) }

    val favoritesVersion = Favorites.version.intValue
    val catalogVersion = Catalog.version.intValue
    val sideState = rememberLazyListState()
    val sideFocus = remember { FocusRequester() }
    val sideMemory = remember { FocusMemory() }

    val categoryList = (categories as? Load.Ready)?.value.orEmpty()
    val allGroups = remember(categoryList) { Groups.build(categoryList) }
    val groups = remember(allGroups, catalogVersion) {
        val hidden = Repo.prefs.hiddenGroups(kind)
        allGroups.filter { it.key !in hidden }
    }
    val open = groups.firstOrNull { it.key == openGroup }

    val side = remember(categoryList, allGroups, groups, open, kind) {
        buildList {
            if (open != null) {
                add(Side.Action(BACK, "‹   ${open.label}"))
                open.categories.forEach { add(Side.Pick(it.id, it.name)) }
            } else {
                add(Side.Action(SEARCH, "Search"))
                add(Side.Pick(FAVORITES, "Favorites"))
                if (kind == Kind.LIVE) add(Side.Pick(RECENT, "Recent"))
                when {
                    allGroups.isNotEmpty() -> {
                        if (groups.isNotEmpty()) add(Side.Label("@regions", "REGIONS"))
                        groups.forEach { add(Side.Region(it)) }
                        add(Side.Action(EDIT, "Choose regions…"))
                    }

                    categoryList.isNotEmpty() -> {
                        add(Side.Label("@categories", "CATEGORIES"))
                        categoryList.forEach { add(Side.Pick(it.id, it.name)) }
                    }
                }
            }
        }
    }

    LaunchedEffect(kind, catalogVersion) {
        categories = load { Repo.categories(kind) }
    }

    // First visit: reopen the category from last time, else favorites, else the first category.
    LaunchedEffect(categories, groups) {
        val list = (categories as? Load.Ready)?.value ?: return@LaunchedEffect
        var landOn = selected
        if (selected == null) {
            val reachable = if (allGroups.isEmpty()) list else groups.flatMap { it.categories }
            val last = Repo.prefs.lastCategory(kind)
            val remembered = when {
                last == FAVORITES || (last == RECENT && kind == Kind.LIVE) -> last
                last != null && reachable.any { it.id == last } -> last
                Favorites.list(kind).isNotEmpty() -> FAVORITES
                else -> null
            }
            selected = remembered ?: reachable.firstOrNull()?.id ?: FAVORITES
            val home = groups.firstOrNull { group -> group.categories.any { it.id == selected } }
            if (remembered != null) {
                openGroup = home?.key
                landOn = selected
            } else {
                // Nothing to go back to yet: show the list of regions rather than the inside of the first one.
                landOn = home?.let { "g:" + it.key } ?: selected
            }
        }
        // Coming back from a detail screen puts the focus on the title that was opened instead.
        if (takeFocus && restoreId == null && focusKey == null) focusKey = landOn
    }

    // Moving through the sidebar previews each category after a short pause.
    LaunchedEffect(focusedPick) {
        val focused = focusedPick ?: return@LaunchedEffect
        if (focused != selected) {
            delay(400)
            selected = focused
        }
    }

    LaunchedEffect(selected, if (selected == FAVORITES) favoritesVersion else 0, catalogVersion) {
        val current = selected ?: return@LaunchedEffect
        if (current != FAVORITES || items !is Load.Ready) items = Load.Loading
        focusedStream = null
        Repo.prefs.setLastCategory(kind, current)
        items = load {
            when (current) {
                FAVORITES -> Favorites.list(kind)
                RECENT -> Repo.prefs.recents()
                else -> Repo.streams(kind, current)
            }
        }
    }

    // Moves the D-pad focus to the sidebar row named by focusKey. The row can take a frame or
    // two to exist (opening a region rebuilds the list), so look again before giving up.
    val currentSide by rememberUpdatedState(side)
    LaunchedEffect(focusKey) {
        val wanted = focusKey ?: return@LaunchedEffect
        var index = currentSide.indexOfFirst { it.key == wanted }
        var waited = 0
        while (index < 0 && waited < 8) {
            withFrameNanos { }
            waited++
            index = currentSide.indexOfFirst { it.key == wanted }
        }
        if (index < 0) {
            // That row isn't reachable (its region is hidden or closed): land on the first real row.
            val fallback = currentSide.firstOrNull { it is Side.Pick || it is Side.Region }?.key
            focusKey = fallback.takeIf { it != wanted }
            return@LaunchedEffect
        }
        sideState.scrollToItem((index - 4).coerceAtLeast(0))
        withFrameNanos { }
        runCatching { sideFocus.requestFocus() }
        focusKey = null
    }

    // Back steps out of an open region before it goes up to the tab bar.
    BackHandler(enabled = open != null) {
        val leaving = openGroup
        openGroup = null
        focusKey = "g:$leaving"
    }

    val title = when (selected) {
        null -> kind.label
        FAVORITES -> "Favorites"
        RECENT -> "Recent"
        else -> allGroups.firstNotNullOfOrNull { group -> group.categories.firstOrNull { it.id == selected }?.name }
            ?: categoryList.firstOrNull { it.id == selected }?.name
            ?: kind.label
    }

    Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, bottom = 18.dp)) {
        GlassPanel(Modifier.width(244.dp).fillMaxHeight()) {
            LazyColumn(
                state = sideState,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxSize().fadeTop(sideState.canScrollBackward).focusMemory(sideMemory),
            ) {
                when (val state = categories) {
                    Load.Loading -> item { Hint("Loading…") }
                    is Load.Failed -> item { Hint(state.message, error = true) }
                    is Load.Ready -> Unit
                }
                items(side, key = { it.key }) { row ->
                    val focusHere = (if (row.key == focusKey) Modifier.focusRequester(sideFocus) else Modifier)
                        .rememberFocus(sideMemory, row.key)
                    when (row) {
                        is Side.Label -> Text(
                            row.text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                            color = Palette.Faint,
                            modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 6.dp),
                        )

                        is Side.Action -> SideRow(row.label, null, selected = false, modifier = focusHere) {
                            when (row.key) {
                                SEARCH -> nav.push(Screen.Search(kind))
                                EDIT -> nav.push(Screen.Regions(kind))
                                BACK -> {
                                    val leaving = openGroup
                                    openGroup = null
                                    focusKey = "g:$leaving"
                                }
                            }
                        }

                        is Side.Region -> SideRow(
                            label = row.group.label,
                            trailing = row.group.categories.size.toString(),
                            selected = row.group.categories.any { it.id == selected },
                            modifier = focusHere,
                        ) {
                            openGroup = row.group.key
                            focusKey = row.group.categories.firstOrNull { it.id == selected }?.id
                                ?: row.group.categories.firstOrNull()?.id
                        }

                        is Side.Pick -> SideRow(
                            label = row.label,
                            trailing = null,
                            selected = selected == row.key,
                            modifier = focusHere,
                            onFocus = { focusedPick = row.key },
                        ) { selected = row.key }
                    }
                }
            }
        }

        Spacer(Modifier.width(22.dp))

        Column(Modifier.weight(1f).fillMaxHeight()) {
            val ready = (items as? Load.Ready)?.value
            if (kind == Kind.LIVE) {
                NowPanel(title, ready?.count { !it.header }, focusedStream)
            } else {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 8.dp)) {
                    ScreenTitle(title, Modifier.weight(1f, fill = false))
                    ready?.let {
                        Text(
                            "${it.size} " + (if (kind == Kind.VOD) "movies" else "series"),
                            fontSize = 13.sp,
                            color = Palette.Dim,
                            modifier = Modifier.padding(start = 14.dp, bottom = 5.dp),
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val state = items) {
                    Load.Loading -> Hint("Loading…")
                    is Load.Failed -> Hint(state.message, error = true)
                    is Load.Ready -> {
                        val list = state.value
                        val onRestored = { restoreId = null }
                        when {
                            list.none { !it.header } -> Hint(
                                when (selected) {
                                    FAVORITES -> "Nothing here yet. Hold OK on a channel or title to add it to Favorites."
                                    RECENT -> "Channels you watch will show up here."
                                    else -> "This category is empty."
                                },
                            )

                            kind == Kind.LIVE -> ChannelGrid(
                                list = list,
                                restoreId = restoreId,
                                onRestored = onRestored,
                                onFocus = { focusedStream = it },
                                onOpen = { stream ->
                                    val playable = list.filter { !it.header }
                                    Launch.live(context, playable, playable.indexOfFirst { it.id == stream.id })
                                },
                            )

                            else -> PosterGrid(kind, list, restoreId, onRestored) { index ->
                                if (kind == Kind.SERIES) restoreId = list[index].id
                                openStream(context, nav, kind, list, index)
                            }
                        }
                    }
                }
            }
        }
    }
}

fun openStream(context: Context, nav: Nav, kind: Kind, list: List<Stream>, index: Int) {
    val stream = list.getOrNull(index) ?: return
    when (kind) {
        Kind.LIVE -> {
            val playable = list.filter { !it.header }
            Launch.live(context, playable, playable.indexOfFirst { it.id == stream.id })
        }

        Kind.VOD -> Launch.movie(context, stream)
        Kind.SERIES -> nav.push(Screen.Series(stream))
    }
}

private fun toggleFavorite(context: Context, kind: Kind, stream: Stream) {
    val added = Favorites.toggle(kind, stream)
    Toast.makeText(context, if (added) "Added to Favorites" else "Removed from Favorites", Toast.LENGTH_SHORT).show()
}

@Composable
private fun Hint(text: String, error: Boolean = false) {
    Text(
        text,
        fontSize = 15.sp,
        color = if (error) Palette.Error else Palette.Dim,
        modifier = Modifier.padding(14.dp),
    )
}

@Composable
private fun SideRow(
    label: String,
    trailing: String?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    Pressable(
        onClick = onClick,
        selected = selected,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.5.dp)
            .onFocusChanged { if (it.isFocused) onFocus() },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            trailing?.let { Text(it, fontSize = 12.sp, color = dim(), modifier = Modifier.padding(start = 8.dp)) }
        }
    }
}

/**
 * The strip above the channel grid. With a channel focused it shows what is on now
 * and next; otherwise it names the open category.
 */
@Composable
private fun NowPanel(category: String, count: Int?, stream: Stream?) {
    val context = LocalContext.current
    val timeFormat = remember { android.text.format.DateFormat.getTimeFormat(context) }
    var entries by remember { mutableStateOf<List<EpgEntry>?>(null) }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }

    LaunchedEffect(stream?.id) {
        entries = null
        val id = stream?.id ?: return@LaunchedEffect
        delay(450) // don't ask the server about every channel the focus passes over
        entries = (load { Repo.epg(id) } as? Load.Ready)?.value ?: emptyList()
    }

    Column(Modifier.fillMaxWidth().height(96.dp).padding(start = 10.dp, end = 10.dp, top = 2.dp)) {
        if (stream == null) {
            ScreenTitle(category)
            Text(
                listOfNotNull(
                    count?.let { if (it == 1) "1 channel" else "$it channels" },
                    "Hold OK on a channel to add it to Favorites",
                ).joinToString("   ·   "),
                fontSize = 13.sp,
                color = Palette.Dim,
                modifier = Modifier.padding(top = 4.dp),
            )
            return@Column
        }

        Text(
            stream.displayName(Kind.LIVE),
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val current = entries?.firstOrNull { it.startMs <= now && now < it.endMs }
        val next = entries?.firstOrNull { it.startMs >= (current?.endMs ?: now) }
        when {
            entries == null -> Text("", fontSize = 14.sp)
            current == null && next == null ->
                Text("No guide information", fontSize = 14.sp, color = Palette.Faint, modifier = Modifier.padding(top = 4.dp))

            else -> {
                current?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                        Text(
                            it.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        ProgressLine(
                            fraction = (now - it.startMs).toFloat() / (it.endMs - it.startMs),
                            modifier = Modifier.padding(start = 14.dp).width(120.dp),
                        )
                        Text(
                            "until ${timeFormat.format(Date(it.endMs))}",
                            fontSize = 12.sp,
                            color = Palette.Dim,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
                next?.let {
                    Text(
                        "Next   ${timeFormat.format(Date(it.startMs))}   ${it.title}",
                        fontSize = 13.sp,
                        color = Palette.Dim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

/** A channel's logo, or its initials when the provider has no usable picture. */
@Composable
fun ChannelLogo(stream: Stream, modifier: Modifier = Modifier) {
    var failed by remember(stream.icon) { mutableStateOf(stream.icon == null) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (failed) {
            val words = Groups.channelName(stream.name).split(' ').filter { word -> word.any { it.isLetterOrDigit() } }
            Text(
                words.take(2).joinToString("") { word -> word.first { it.isLetterOrDigit() }.uppercase() },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Palette.Faint,
            )
        } else {
            AsyncImage(
                model = stream.icon,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Live channels as a wall of logo cards, with the provider's divider rows as section titles. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ChannelGrid(
    list: List<Stream>,
    restoreId: String?,
    onRestored: () -> Unit,
    onFocus: (Stream?) -> Unit,
    onOpen: (Stream) -> Unit,
) {
    val context = LocalContext.current
    val state = rememberLazyGridState()
    val restoreFocus = remember { FocusRequester() }
    val firstItem = remember { SafeRequester() }
    val memory = remember(list) { FocusMemory() }
    val favoritesVersion = Favorites.version.intValue
    val firstPlayable = remember(list) { list.indexOfFirst { !it.header } }

    LaunchedEffect(list, restoreId) {
        val id = restoreId ?: return@LaunchedEffect
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            state.scrollToItem(index)
            withFrameNanos { }
            runCatching { restoreFocus.requestFocus() }
        }
        onRestored()
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        state = state,
        // Room for a focused card to grow without being cut off at the edges.
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .fadeTop(state.canScrollBackward)
            .onFocusChanged { if (!it.hasFocus) onFocus(null) }
            // Coming in from the side returns to the card you left, or the first one on a fresh list.
            .focusMemory(memory) {
                if (restoreId == null && firstItem.attached && state.firstVisibleItemIndex == 0) firstItem.requester else FocusRequester.Default
            },
    ) {
        items(
            count = list.size,
            key = { list[it].id },
            span = { GridItemSpan(if (list[it].header) maxLineSpan else 1) },
            contentType = { list[it].header },
        ) { index ->
            val stream = list[index]
            if (stream.header) {
                Text(
                    stream.name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    color = Palette.Faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, top = if (index == 0) 0.dp else 8.dp),
                )
                return@items
            }
            val favorite = remember(favoritesVersion, stream.id) { Favorites.isFavorite(Kind.LIVE, stream.id) }
            ArtCard(
                onClick = { onOpen(stream) },
                onLongClick = { toggleFavorite(context, Kind.LIVE, stream) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .then(if (index == firstPlayable) Modifier.safeFocusRequester(firstItem) else Modifier)
                    .then(if (stream.id == restoreId) Modifier.focusRequester(restoreFocus) else Modifier)
                    .rememberFocus(memory, stream.id)
                    .onFocusChanged { if (it.isFocused) onFocus(stream) },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
                ) {
                    ChannelLogo(stream, Modifier.fillMaxWidth().weight(1f))
                    Text(
                        stream.displayName(Kind.LIVE),
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (favorite) {
                    Text(
                        "★",
                        fontSize = 12.sp,
                        color = Palette.Star,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 8.dp),
                    )
                }
            }
        }
    }
}

/**
 * A vertical list of streams, used for search results.
 * [restoreId] names an item to scroll to and focus once, e.g. when coming back from a detail screen.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StreamList(
    kind: Kind,
    list: List<Stream>,
    restoreId: String?,
    onRestored: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (Int) -> Unit,
) {
    val context = LocalContext.current
    val state = rememberLazyListState()
    val restoreFocus = remember { FocusRequester() }
    val firstItem = remember { SafeRequester() }
    val memory = remember(list) { FocusMemory() }
    val favoritesVersion = Favorites.version.intValue

    LaunchedEffect(list, restoreId) {
        val id = restoreId ?: return@LaunchedEffect
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            state.scrollToItem(index)
            withFrameNanos { }
            runCatching { restoreFocus.requestFocus() }
        }
        onRestored()
    }

    LazyColumn(
        state = state,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = modifier
            .fillMaxSize()
            .focusMemory(memory) {
                if (restoreId == null && firstItem.attached && state.firstVisibleItemIndex == 0) firstItem.requester else FocusRequester.Default
            },
    ) {
        itemsIndexed(list, key = { _, stream -> stream.id }) { index, stream ->
            val favorite = remember(favoritesVersion, stream.id) { Favorites.isFavorite(kind, stream.id) }
            Pressable(
                onClick = { onOpen(index) },
                onLongClick = { toggleFavorite(context, kind, stream) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.5.dp)
                    .then(if (index == 0) Modifier.safeFocusRequester(firstItem) else Modifier)
                    .then(if (stream.id == restoreId) Modifier.focusRequester(restoreFocus) else Modifier)
                    .rememberFocus(memory, stream.id),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    if (kind == Kind.LIVE) {
                        ChannelLogo(stream, Modifier.size(width = 54.dp, height = 32.dp))
                    } else {
                        AsyncImage(
                            model = stream.icon,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 26.dp, height = 38.dp).clip(Shapes.Row).background(Palette.Raised),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        stream.displayName(kind),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (favorite) Text("★", fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

/** Poster wall for movies and series. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PosterGrid(
    kind: Kind,
    list: List<Stream>,
    restoreId: String?,
    onRestored: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    val context = LocalContext.current
    val state = rememberLazyGridState()
    val restoreFocus = remember { FocusRequester() }
    val firstItem = remember { SafeRequester() }
    val memory = remember(list) { FocusMemory() }
    val favoritesVersion = Favorites.version.intValue

    LaunchedEffect(list, restoreId) {
        val id = restoreId ?: return@LaunchedEffect
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            state.scrollToItem(index)
            withFrameNanos { }
            runCatching { restoreFocus.requestFocus() }
        }
        onRestored()
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        state = state,
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .fadeTop(state.canScrollBackward)
            .focusMemory(memory) {
                if (restoreId == null && firstItem.attached && state.firstVisibleItemIndex == 0) firstItem.requester else FocusRequester.Default
            },
    ) {
        items(count = list.size, key = { list[it].id }) { index ->
            val stream = list[index]
            val favorite = remember(favoritesVersion, stream.id) { Favorites.isFavorite(kind, stream.id) }
            ArtCard(
                onClick = { onOpen(index) },
                onLongClick = { toggleFavorite(context, kind, stream) },
                shape = Shapes.Row,
                modifier = Modifier
                    .then(if (index == 0) Modifier.safeFocusRequester(firstItem) else Modifier)
                    .then(if (stream.id == restoreId) Modifier.focusRequester(restoreFocus) else Modifier)
                    .rememberFocus(memory, stream.id),
            ) {
                Column {
                    AsyncImage(
                        model = stream.icon,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(Palette.Raised),
                    )
                    Text(
                        (if (favorite) "★ " else "") + stream.name,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

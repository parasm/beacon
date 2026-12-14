package local.beacon.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import local.beacon.tv.data.Kind
import local.beacon.tv.data.Repo
import local.beacon.tv.data.Stream

private const val MAX_RESULTS = 300

@Composable
fun SearchScreen(kind: Kind, nav: Nav) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var all by remember { mutableStateOf<Load<List<Stream>>>(Load.Loading) }
    var results by remember { mutableStateOf<List<Stream>>(emptyList()) }
    var restoreId by rememberSaveable { mutableStateOf<String?>(null) }
    val fieldFocus = remember { FocusRequester() }

    // Searching needs the complete list for this section; it is fetched once and cached.
    LaunchedEffect(kind) { all = load { Repo.streams(kind, null) } }

    LaunchedEffect(query, all) {
        val list = (all as? Load.Ready)?.value ?: return@LaunchedEffect
        val text = query.trim()
        if (text.length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        // Every word has to appear somewhere in the name, so "us espn" finds "US| ESPN HD".
        val words = text.split(' ').filter { it.isNotEmpty() }
        results = withContext(Dispatchers.Default) {
            list.asSequence()
                .filter { stream -> !stream.header && words.all { stream.name.contains(it, ignoreCase = true) } }
                .take(MAX_RESULTS)
                .toList()
        }
    }

    LaunchedEffect(Unit) {
        if (restoreId == null) runCatching { fieldFocus.requestFocus() }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        ScreenTitle("Search ${kind.label}")
        Box(Modifier.width(520.dp).padding(top = 10.dp)) {
            Field(
                label = "Type at least two letters",
                value = query,
                onValueChange = { query = it },
                imeAction = ImeAction.Search,
                keyboardActions = KeyboardActions(onSearch = { focusManager.moveFocus(FocusDirection.Down) }),
                modifier = Modifier.focusRequester(fieldFocus),
            )
        }
        val status = when (val state = all) {
            Load.Loading -> "Loading the full list from the server. This can take a moment the first time…"
            is Load.Failed -> state.message
            is Load.Ready -> when {
                query.trim().length < 2 -> "${state.value.count { !it.header }} " + (if (kind == Kind.LIVE) "channels" else "titles") + " to search"
                results.isEmpty() -> "No matches"
                results.size >= MAX_RESULTS -> "Showing the first $MAX_RESULTS matches"
                results.size == 1 -> "1 match"
                else -> "${results.size} matches"
            }
        }
        Text(
            status,
            fontSize = 14.sp,
            color = if (all is Load.Failed) Palette.Error else Palette.Dim,
            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
        )
        StreamList(
            kind = kind,
            list = results,
            restoreId = restoreId,
            onRestored = { restoreId = null },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onOpen = { index ->
                if (kind == Kind.SERIES) restoreId = results.getOrNull(index)?.id
                openStream(context, nav, kind, results, index)
            },
        )
    }
}

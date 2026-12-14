package local.beacon.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import local.beacon.tv.data.Kind
import local.beacon.tv.data.Repo

private enum class Tab(val label: String, val kind: Kind?) {
    LIVE("Live TV", Kind.LIVE),
    MOVIES("Movies", Kind.VOD),
    SERIES("Series", Kind.SERIES),
    SETTINGS("Settings", null),
}

/**
 * The app's home: a pill-shaped tab bar across the top, tvOS style, with the chosen
 * section underneath. Moving along the bar switches section straight away, and Back
 * from anywhere in a section returns to the bar before it leaves the app.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MainScreen(nav: Nav) {
    val tabs = Tab.entries
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val holder = rememberSaveableStateHolder()
    val requesters = remember { tabs.map { SafeRequester() } }
    var barFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    BackHandler(enabled = !barFocused) { runCatching { requesters[tabIndex].requester.requestFocus() } }

    // Learns which stream formats the account allows before the first channel is opened.
    LaunchedEffect(Unit) { load { Repo.account() } }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .onFocusChanged { barFocused = it.hasFocus }
                    // Coming up from a section lands on its own tab, not whichever is nearest.
                    .focusProperties {
                        enter = { requesters[tabIndex].takeIf { it.attached }?.requester ?: FocusRequester.Default }
                    }
                    .focusGroup()
                    .background(Palette.Panel, Shapes.Pill)
                    .border(1.dp, Palette.Outline, Shapes.Pill)
                    .padding(4.dp),
            ) {
                tabs.forEachIndexed { index, tab ->
                    Pressable(
                        onClick = {
                            tabIndex = index
                            focusManager.moveFocus(FocusDirection.Down)
                        },
                        selected = index == tabIndex,
                        shape = Shapes.Pill,
                        focusedScale = 1.06f,
                        modifier = Modifier
                            .safeFocusRequester(requesters[index])
                            .onFocusChanged { if (it.isFocused) tabIndex = index },
                    ) {
                        Text(
                            tab.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val tab = tabs[tabIndex]
            holder.SaveableStateProvider(tab.name) {
                // A section reached by moving along the tab bar must not pull the focus off it.
                val takeFocus = remember { !barFocused }
                when (val kind = tab.kind) {
                    null -> SettingsScreen(nav, takeFocus)
                    else -> BrowseScreen(kind, nav, takeFocus)
                }
            }
        }
    }
}

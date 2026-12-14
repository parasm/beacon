package local.beacon.tv.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import local.beacon.tv.BuildConfig
import local.beacon.tv.data.Account
import local.beacon.tv.data.Category
import local.beacon.tv.data.Groups
import local.beacon.tv.data.Kind
import local.beacon.tv.data.Repo
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(nav: Nav, takeFocus: Boolean) {
    val context = LocalContext.current
    var liveExt by remember { mutableStateOf(Repo.liveFormats().first) }
    var account by remember { mutableStateOf<Load<Account>>(Load.Loading) }
    val credentials = Repo.api?.credentials
    val first = remember { FocusRequester() }

    LaunchedEffect(Unit) { if (takeFocus) runCatching { first.requestFocus() } }
    LaunchedEffect(Unit) { account = load { Repo.account() } }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.width(640.dp),
        ) {
            item {
                SettingRow(
                    title = "Account",
                    detail = when (val state = account) {
                        Load.Loading -> "Checking…"
                        is Load.Failed -> state.message
                        is Load.Ready -> describe(state.value)
                    },
                    value = credentials?.username,
                    modifier = Modifier.focusRequester(first),
                ) { nav.push(Screen.Setup) }
            }
            item {
                SettingRow("Regions", "Pick which countries and bundles appear in the Live TV sidebar") {
                    nav.push(Screen.Regions(Kind.LIVE))
                }
            }
            item {
                SettingRow(
                    title = "Live stream format",
                    detail = "The other format is tried automatically when a channel won't start",
                    value = if (liveExt == "ts") "MPEG-TS" else "HLS",
                ) {
                    val (current, other) = Repo.liveFormats()
                    if (other == null) {
                        toast("This account only allows " + (if (current == "ts") "MPEG-TS" else "HLS"))
                    } else {
                        Repo.prefs.liveExt = other
                        liveExt = other
                    }
                }
            }
            item {
                SettingRow("Refresh channel lists", "Download the categories and channels again from the provider") {
                    Repo.clearCache()
                    Catalog.changed()
                    toast("Lists will be refreshed")
                }
            }
            item {
                SettingRow("Clear favorites and history", "Removes favorites, recent channels and resume points") {
                    Repo.prefs.clearLibrary()
                    Favorites.reload()
                    toast("Cleared")
                }
            }
            item {
                SettingRow("Sign out", "Removes the saved login from this device") {
                    Repo.signOut()
                    Favorites.reload()
                    nav.reset(Screen.Setup)
                }
            }
            item {
                Text(
                    "Beacon ${BuildConfig.VERSION_NAME}",
                    fontSize = 12.sp,
                    color = Palette.Faint,
                    modifier = Modifier.padding(start = 18.dp, top = 6.dp),
                )
            }
        }
    }
}

private fun describe(account: Account): String {
    val parts = ArrayList<String>()
    parts += account.status
    account.expiresAtSec?.let {
        parts += "expires " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it * 1000))
    }
    account.maxConnections?.let {
        parts += if (it == "1") "1 stream at a time" else "$it streams at a time"
    }
    return parts.joinToString("   ·   ")
}

@Composable
private fun SettingRow(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    onClick: () -> Unit,
) {
    Pressable(
        onClick = onClick,
        idleColor = Palette.Panel,
        shape = Shapes.Card,
        focusedScale = 1.02f,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 11.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, fontSize = 12.sp, color = dim(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            value?.let { Text(it, fontSize = 14.sp, color = dim(), modifier = Modifier.padding(start = 16.dp)) }
        }
    }
}

/**
 * A checklist of the provider's regions. Unticked ones disappear from the sidebar,
 * which is what makes a provider with hundreds of categories manageable.
 */
@Composable
fun RegionsScreen(kind: Kind, @Suppress("UNUSED_PARAMETER") nav: Nav) {
    var categories by remember { mutableStateOf<Load<List<Category>>>(Load.Loading) }
    var hidden by remember { mutableStateOf(Repo.prefs.hiddenGroups(kind)) }
    val first = remember { FocusRequester() }

    LaunchedEffect(kind) {
        categories = load { Repo.categories(kind) }
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }

    fun save(next: Set<String>) {
        hidden = next
        Repo.prefs.setHiddenGroups(kind, next)
        Catalog.changed()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
        ScreenTitle("Choose regions")
        Text(
            "Only ticked regions appear in the ${kind.label} sidebar. Press Back when you're done.",
            fontSize = 13.sp,
            color = Palette.Dim,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        when (val state = categories) {
            Load.Loading -> Text("Loading…", fontSize = 15.sp, color = Palette.Dim)
            is Load.Failed -> Text(state.message, fontSize = 15.sp, color = Palette.Error)
            is Load.Ready -> {
                val groups = remember(state.value) { Groups.build(state.value) }
                if (groups.isEmpty()) {
                    Text("This provider's categories aren't split into regions.", fontSize = 15.sp, color = Palette.Dim)
                    return@Column
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item {
                        RegionToggle("Show all", null, ticked = null, Modifier.focusRequester(first)) { save(emptySet()) }
                    }
                    item {
                        RegionToggle("Hide all", null, ticked = null) { save(groups.map { it.key }.toSet()) }
                    }
                    items(groups, key = { it.key }) { group ->
                        RegionToggle(group.label, group.categories.size, ticked = group.key !in hidden) {
                            save(if (group.key in hidden) hidden - group.key else hidden + group.key)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegionToggle(label: String, count: Int?, ticked: Boolean?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Pressable(onClick = onClick, idleColor = Palette.Panel, modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            if (ticked != null) {
                Text(if (ticked) "✓" else "", fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
            }
            Text(
                label,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (ticked == false) dim() else androidx.tv.material3.LocalContentColor.current,
                modifier = Modifier.weight(1f),
            )
            count?.let { Text(it.toString(), fontSize = 12.sp, color = dim()) }
        }
    }
}

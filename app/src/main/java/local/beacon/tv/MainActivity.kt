package local.beacon.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import local.beacon.tv.data.Repo
import local.beacon.tv.ui.Backdrop
import local.beacon.tv.ui.BeaconTheme
import local.beacon.tv.ui.MainScreen
import local.beacon.tv.ui.Nav
import local.beacon.tv.ui.RegionsScreen
import local.beacon.tv.ui.Screen
import local.beacon.tv.ui.SearchScreen
import local.beacon.tv.ui.SeriesScreen
import local.beacon.tv.ui.SetupScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.init(applicationContext)
        setContent { BeaconTheme { AppRoot() } }
    }
}

@Composable
private fun AppRoot() {
    val stack = remember { mutableStateListOf(if (Repo.api != null) Screen.Main else Screen.Setup) }
    val holder = rememberSaveableStateHolder()
    val nav = remember { Nav(stack, holder) }
    val current = stack.last()

    BackHandler(enabled = stack.size > 1) { nav.pop() }

    Backdrop {
        holder.SaveableStateProvider(current.key) {
            when (current) {
                Screen.Setup -> SetupScreen(nav)
                Screen.Main -> MainScreen(nav)
                is Screen.Search -> SearchScreen(current.kind, nav)
                is Screen.Series -> SeriesScreen(current.stream, nav)
                is Screen.Regions -> RegionsScreen(current.kind, nav)
            }
        }
    }
}

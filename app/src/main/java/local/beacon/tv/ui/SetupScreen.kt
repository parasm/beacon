package local.beacon.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import local.beacon.tv.BuildConfig
import local.beacon.tv.data.Credentials
import local.beacon.tv.data.Repo
import local.beacon.tv.data.XtreamUrls

@Composable
fun SetupScreen(nav: Nav) {
    val initial = remember {
        Repo.api?.credentials
            ?: Credentials(BuildConfig.DEFAULT_SERVER, BuildConfig.DEFAULT_USERNAME, BuildConfig.DEFAULT_PASSWORD)
    }
    var server by rememberSaveable { mutableStateOf(initial.server) }
    var username by rememberSaveable { mutableStateOf(initial.username) }
    var password by rememberSaveable { mutableStateOf(initial.password) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val serverFocus = remember { FocusRequester() }
    val connectFocus = remember { FocusRequester() }

    fun connect() {
        if (busy) return
        // Pasting a whole M3U / player_api link into the server box fills in all three fields.
        XtreamUrls.credentialsFromLink(server)?.let {
            server = it.server
            username = it.username
            password = it.password
        }
        val credentials = Credentials(server.trim(), username.trim(), password.trim())
        if (credentials.server.isEmpty() || credentials.username.isEmpty() || credentials.password.isEmpty()) {
            error = "Fill in the server address, username and password."
            return
        }
        busy = true
        error = null
        scope.launch {
            val result = load { Repo.verify(credentials) }
            busy = false
            when (result) {
                is Load.Ready -> {
                    Repo.saveCredentials(credentials, result.value)
                    Favorites.reload()
                    Catalog.changed()
                    nav.reset(Screen.Main)
                }

                is Load.Failed -> error = result.message
                Load.Loading -> Unit
            }
        }
    }

    LaunchedEffect(Unit) {
        // With details already filled in, start on Connect so the keyboard doesn't pop up.
        runCatching { (if (initial.server.isBlank()) serverFocus else connectFocus).requestFocus() }
    }

    // Everything sits in the top half of the screen: the TV's on-screen keyboard
    // covers the bottom half, and the box being typed into has to stay visible.
    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 20.dp)) {
        ScreenTitle("Connect to your provider")
        Text(
            "Enter the Xtream Codes details from your provider. You can also paste your full M3U link into the server box.",
            fontSize = 14.sp,
            color = Palette.Dim,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(10.dp))
        Column(Modifier.width(620.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val next = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
            Field(
                label = "Server address, for example http://example.com:8080",
                value = server,
                onValueChange = { server = it },
                keyboardType = KeyboardType.Uri,
                keyboardActions = next,
                modifier = Modifier.focusRequester(serverFocus),
            )
            Field(
                label = "Username",
                value = username,
                onValueChange = { username = it },
                // Shown as plain text on purpose: provider logins are random strings,
                // and typing them blind with a remote is error-prone.
                keyboardType = KeyboardType.Password,
                keyboardActions = next,
            )
            Field(
                label = "Password",
                value = password,
                onValueChange = { password = it },
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { focusManager.moveFocus(FocusDirection.Down) }),
            )
            Pressable(
                onClick = { connect() },
                idleColor = Palette.Raised,
                shape = Shapes.Pill,
                modifier = Modifier.padding(top = 6.dp).focusRequester(connectFocus),
            ) {
                Text(
                    if (busy) "Connecting…" else "Connect",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 30.dp, vertical = 10.dp),
                )
            }
        }
        error?.let {
            Text(it, color = Palette.Error, fontSize = 15.sp, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

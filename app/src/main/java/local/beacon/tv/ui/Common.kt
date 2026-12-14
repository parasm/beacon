package local.beacon.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import androidx.compose.foundation.BorderStroke
import kotlinx.coroutines.CancellationException
import local.beacon.tv.data.AuthException
import local.beacon.tv.data.Kind
import local.beacon.tv.data.Repo
import local.beacon.tv.data.Stream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * The look borrows from tvOS: near-black backdrop, translucent "glass" panels,
 * and a focused item that lifts and turns white rather than gaining a coloured ring.
 */
object Palette {
    val Bg = Color(0xFF09090B)
    val BgTop = Color(0xFF1E1E26)
    val Scrim = Color(0xF0101014)

    /** Translucent white fills for panels on the dark backdrop. */
    val Panel = Color(0x12FFFFFF)
    val Raised = Color(0x1FFFFFFF)
    val Selected = Color(0x2EFFFFFF)
    val Card = Color(0xFF2B2B33)
    val CardFocused = Color(0xFF474752)
    val Outline = Color(0x1FFFFFFF)

    val Focus = Color(0xFFF5F5F7)
    val OnFocus = Color(0xFF1D1D1F)

    val Text = Color(0xFFF5F5F7)
    val Dim = Color(0x99EBEBF5)
    val Faint = Color(0x61EBEBF5)

    val Accent = Color(0xFF0A84FF)
    val Live = Color(0xFFFF453A)
    val Star = Color(0xFFFFD60A)
    val Error = Color(0xFFFF6961)
}

object Shapes {
    val Panel = RoundedCornerShape(22.dp)
    val Card = RoundedCornerShape(16.dp)
    val Row = RoundedCornerShape(12.dp)
    val Pill = RoundedCornerShape(50)
}

@Composable
fun BeaconTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            background = Palette.Bg,
            surface = Palette.Bg,
            onBackground = Palette.Text,
            onSurface = Palette.Text,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides Palette.Text, content = content)
    }
}

/** The app-wide backdrop: a dark vertical fade with a faint cool glow in the top-left corner. */
@Composable
fun Backdrop(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Palette.BgTop, Palette.Bg)))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0x333A5BA8), Color.Transparent),
                    center = Offset(0f, 0f),
                    radius = 1400f,
                ),
            ),
        content = content,
    )
}

/** Secondary text that stays readable on both the dark backdrop and a white focused row. */
@Composable
fun dim(): Color = LocalContentColor.current.copy(alpha = 0.6f)

// ---------------------------------------------------------------- navigation

sealed class Screen(val key: String) {
    data object Setup : Screen("setup")

    /** The tabbed shell: Live TV, Movies, Series, Settings. */
    data object Main : Screen("main")
    data class Search(val kind: Kind) : Screen("search-${kind.name}")
    data class Series(val stream: Stream) : Screen("series-${stream.id}")
    data class Regions(val kind: Kind) : Screen("regions-${kind.name}")
}

class Nav(private val stack: SnapshotStateList<Screen>, private val holder: SaveableStateHolder) {
    fun push(screen: Screen) {
        if (stack.lastOrNull() != screen) stack.add(screen)
    }

    fun pop() {
        if (stack.size > 1) holder.removeState(stack.removeAt(stack.lastIndex).key)
    }

    /** Replaces the whole back stack, e.g. after signing in or out. */
    fun reset(screen: Screen) {
        stack.forEach { holder.removeState(it.key) }
        stack.clear()
        stack.add(screen)
    }
}

// ------------------------------------------------------------- async loading

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

suspend fun <T> load(block: suspend () -> T): Load<T> = try {
    Load.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Load.Failed(e.userMessage())
}

fun Throwable.userMessage(): String = when (this) {
    is AuthException -> message ?: "The server rejected that login"
    is UnknownHostException -> "Can't find that server. Check the address and the network connection."
    is SocketTimeoutException -> "The server took too long to answer."
    is ConnectException -> "Can't connect to the server."
    is SSLException -> "The secure connection failed. If the address starts with https://, try http://."
    else -> message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}

// -------------------------------------------------------------------- library

/** Favorites, mirrored in memory so screens can react to changes immediately. */
object Favorites {
    /** Bumped on every change; read it in a composable to recompose when favorites change. */
    val version = mutableIntStateOf(0)

    private val cache = HashMap<Kind, LinkedHashMap<String, Stream>>()

    private fun map(kind: Kind): LinkedHashMap<String, Stream> = cache.getOrPut(kind) {
        LinkedHashMap<String, Stream>().apply { Repo.prefs.favorites(kind).forEach { put(it.id, it) } }
    }

    fun list(kind: Kind): List<Stream> = map(kind).values.toList()

    fun isFavorite(kind: Kind, id: String): Boolean = map(kind).containsKey(id)

    /** Returns true if the stream is a favorite after the toggle. */
    fun toggle(kind: Kind, stream: Stream): Boolean {
        val map = map(kind)
        val added = map.remove(stream.id) == null
        if (added) map[stream.id] = stream
        Repo.prefs.saveFavorites(kind, map.values.toList())
        version.intValue++
        return added
    }

    fun reload() {
        cache.clear()
        version.intValue++
    }
}

/** Bumped when the set of hidden regions or the downloaded lists change, so open screens rebuild. */
object Catalog {
    val version = mutableIntStateOf(0)

    fun changed() {
        version.intValue++
    }
}

// ----------------------------------------------------------------- components

/**
 * A D-pad focusable, clickable surface. Focused, it turns white with dark text and
 * lifts slightly; [selected] marks the current choice while focus is elsewhere.
 */
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    focusedScale: Float = 1.03f,
    shape: Shape = Shapes.Row,
    idleColor: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.Selected else idleColor,
            contentColor = Palette.Text,
            focusedContainerColor = Palette.Focus,
            focusedContentColor = Palette.OnFocus,
            pressedContainerColor = Palette.Focus,
            pressedContentColor = Palette.OnFocus,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale, pressedScale = focusedScale * 0.98f),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(elevationColor = Color(0x99000000), elevation = 14.dp)),
        content = content,
    )
}

/**
 * A focusable tile for artwork. It keeps its dark fill when focused (logos and posters
 * are drawn for dark backgrounds) and instead grows and gains a white edge.
 */
@Composable
fun ArtCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    focusedScale: Float = 1.08f,
    shape: Shape = Shapes.Card,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            // A mid grey, so both white-on-clear and black-on-clear logos stay visible.
            containerColor = Palette.Card,
            contentColor = Palette.Text,
            focusedContainerColor = Palette.CardFocused,
            focusedContentColor = Color.White,
            pressedContainerColor = Palette.CardFocused,
            pressedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale, pressedScale = focusedScale * 0.97f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.5.dp, Palette.Focus), shape = shape),
            pressedBorder = Border(BorderStroke(2.5.dp, Palette.Focus), shape = shape),
        ),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(elevationColor = Color(0xB3000000), elevation = 18.dp)),
        content = content,
    )
}

/**
 * A focus requester that knows whether anything is attached to it right now.
 *
 * Handing the focus system a requester with nothing behind it throws, and list items
 * come and go, so every requester used as a "land here" target is checked first. The
 * count is kept by a modifier node sitting beside the requester, which makes it exact
 * even in the middle of a list being rebuilt.
 */
class SafeRequester {
    val requester = FocusRequester()
    internal var attachedNodes = 0
    val attached: Boolean get() = attachedNodes > 0
}

fun Modifier.safeFocusRequester(target: SafeRequester): Modifier =
    this.then(AttachCountElement(target)).focusRequester(target.requester)

private data class AttachCountElement(val target: SafeRequester) : ModifierNodeElement<AttachCountNode>() {
    override fun create() = AttachCountNode(target)

    override fun update(node: AttachCountNode) {
        if (node.target === target) return
        if (node.isAttached) {
            node.target.attachedNodes--
            target.attachedNodes++
        }
        node.target = target
    }
}

private class AttachCountNode(var target: SafeRequester) : Modifier.Node() {
    override fun onAttach() {
        target.attachedNodes++
    }

    override fun onDetach() {
        target.attachedNodes--
    }
}

/**
 * Remembers which item of a list last had the focus, so that coming back into the list
 * lands on it again. This stands in for Compose's own focusRestorer, which crashes on
 * scrolling lists in this Compose version ("Release should only be called once").
 */
@Stable
class FocusMemory {
    internal val target = SafeRequester()

    /** The item that last had the focus. */
    internal var key by mutableStateOf<Any?>(null)
}

/** Put on the list: entering it goes to the remembered item, or to [fallback] when there isn't one. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.focusMemory(memory: FocusMemory, fallback: () -> FocusRequester = { FocusRequester.Default }): Modifier =
    focusProperties { enter = { if (memory.target.attached) memory.target.requester else fallback() } }

/** Put on each focusable item of the list, with a [key] that identifies it. */
@Composable
fun Modifier.rememberFocus(memory: FocusMemory, key: Any): Modifier =
    this
        .then(if (memory.key == key) Modifier.safeFocusRequester(memory.target) else Modifier)
        .onFocusChanged { if (it.isFocused) memory.key = key }

/** Lets scrolled content melt away at the top edge instead of being cut off in a hard line. */
fun Modifier.fadeTop(enabled: Boolean, height: Dp = 22.dp): Modifier =
    if (!enabled) {
        this
    } else {
        graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = height.toPx()),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** A translucent rounded container, the app's stand-in for tvOS materials. */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, shape: Shape = Shapes.Panel, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .clip(shape)
            .background(Palette.Panel)
            .border(1.dp, Palette.Outline, shape),
        content = content,
    )
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = modifier)
}

/** A thin rounded progress track, used for "how far through the programme are we". */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, color: Color = Palette.Text) {
    Box(modifier.height(height).clip(Shapes.Pill).background(Palette.Selected)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color, Shapes.Pill))
    }
}

/** Labelled single-line text input. Press OK on it to open the on-screen keyboard. */
@Composable
fun Field(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Column {
        Text(label, fontSize = 12.sp, color = Palette.Dim, modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = if (focused) Palette.OnFocus else Palette.Text, fontSize = 17.sp),
            cursorBrush = SolidColor(Palette.Accent),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = keyboardActions,
            modifier = modifier
                .fillMaxWidth()
                // A text box would otherwise swallow Up / Down as cursor movement and trap
                // the remote. While the keyboard is open it gets the D-pad instead of us.
                .onPreviewKeyEvent { event ->
                    when (event.key) {
                        Key.DirectionDown, Key.DirectionUp -> {
                            if (event.type == KeyEventType.KeyDown) {
                                focusManager.moveFocus(if (event.key == Key.DirectionDown) FocusDirection.Down else FocusDirection.Up)
                            }
                            true
                        }

                        Key.DirectionCenter -> {
                            if (event.type == KeyEventType.KeyDown) keyboard?.show()
                            true
                        }

                        else -> false
                    }
                }
                .onFocusChanged { focused = it.isFocused }
                .background(if (focused) Palette.Focus else Palette.Raised, Shapes.Row)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

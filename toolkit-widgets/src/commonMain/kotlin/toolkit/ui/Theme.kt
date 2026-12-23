package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import toolkit.text.Languages

/**
 * The editor look: a calm dark UI that leaves the environment the brightest thing on screen, with one moonlit
 * accent for selection and focus, and the axis colours every engine user already knows.
 */
@Immutable
class EditorColors(
    val window: Color = Color(0xFF14151A),
    val panel: Color = Color(0xFF1B1C22),
    val panelRaised: Color = Color(0xFF22242B),
    val header: Color = Color(0xFF1F2026),
    val field: Color = Color(0xFF121317),
    val fieldHover: Color = Color(0xFF181A1F),
    val border: Color = Color(0xFF2C2E37),
    val borderStrong: Color = Color(0xFF3A3D48),
    val hover: Color = Color(0xFF2A2C35),
    val pressed: Color = Color(0xFF33363F),
    val text: Color = Color(0xFFE4E6EC),
    val textSecondary: Color = Color(0xFFA3A7B3),
    /** Hints, shortcuts and details: quieter than labels, yet readable at small sizes, 4.5:1 or more on every panel. */
    val textMuted: Color = Color(0xFF8B8F9C),
    /** What cannot be used now: disabled controls and menu items, dimmer than anything that informs. */
    val textDisabled: Color = Color(0xFF5A5E6A),
    val accent: Color = Color(0xFF8AB4FF),
    val accentStrong: Color = Color(0xFF5B8DEF),
    val selection: Color = Color(0xFF2B3B5E),
    val selectionInactive: Color = Color(0xFF2A2D36),
    val focus: Color = Color(0xFF8AB4FF),
    val axisX: Color = Color(0xFFEF5B5B),
    val axisY: Color = Color(0xFF6CCB5F),
    val axisZ: Color = Color(0xFF4F8BFF),
    val warning: Color = Color(0xFFF2B53D),
    val error: Color = Color(0xFFEF5B5B),
    val success: Color = Color(0xFF6CCB5F),
    /** Prefab instances and what they make, and what was changed on them. */
    val prefab: Color = Color(0xFF7CC4FF),
    val play: Color = Color(0xFF3FB27F),
    /** Tints the whole frame while the game runs, so play mode is unmistakable. */
    val playTint: Color = Color(0xFF2E7D5B),
    val shadow: Color = Color(0x80000000),
    val scrim: Color = Color(0x99000000),
)

/**
 * The family the interface draws its text in: the system's own on a desktop ([FontFamily.Default]); on a page, which
 * cannot reach the system's, one with the same measures as the desktop's (Windows' Segoe UI), set as the page starts.
 */
var interfaceFamily: FontFamily = FontFamily.Default

/**
 * The signs the interface writes: arrows, a key's signs (⌘ ⇧ ⌥), pointers, minus, checks. The toolkit carries them
 * (Toolkit Symbols, fonts/toolkit-symbols.ttf) and the interface's text draws them from it ([signed]), ahead of the
 * text's own font, on the desktop as on a page: never from whatever font the system has (Segoe UI's own arrows on
 * Windows), nor one a page would fetch.
 */
internal val symbolFamily: FontFamily? by lazy { symbolFont()?.let { FontFamily(it) } }

/** Toolkit Symbols, as the platform reads it: from the classpath on the desktop, from beside the page on a page. */
internal expect fun symbolFont(): Font?

@Immutable
class EditorType(
    val family: FontFamily = interfaceFamily,
    val body: TextStyle = TextStyle(fontFamily = family, fontSize = 12.5.sp, lineHeight = 16.sp),
    val label: TextStyle = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 16.sp),
    val small: TextStyle = TextStyle(fontFamily = family, fontSize = 11.sp, lineHeight = 14.sp),
    val heading: TextStyle = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
    val title: TextStyle = TextStyle(fontFamily = family, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    val display: TextStyle = TextStyle(fontFamily = family, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Light),
    val mono: TextStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp),
)

/** Sizes shared by every control, so rows line up across panels. */
object Metrics {
    val rowHeight = 24.dp
    val fieldHeight = 22.dp
    val headerHeight = 30.dp
    val toolbarHeight = 36.dp
    val radius = 4.dp
    val panelPadding = 8.dp
    val indent = 14.dp

    /** A row's label column where English is shown; [forWords] in any other language. */
    val labelWidth = 112.dp

    /** The least a row's label is given, however narrow the panel (docs/ux-standards.md I13). */
    val labelMinWidth = 72.dp

    /** The most a row's editor stretches, so a wide panel gives no field the width of a page beside a short name. */
    val inputMaxWidth = 360.dp
    val iconSize = 16.dp
}

/**
 * This width, chosen for English words, as wide as the language shown needs for its own ([toolkit.text.Language.room]):
 * the same in English, a quarter wider in German.
 */
fun Dp.forWords(): Dp = this * Languages.current.room

val LocalColors = staticCompositionLocalOf { EditorColors() }
val LocalType = staticCompositionLocalOf { EditorType() }

object Theme {
    val colors: EditorColors @Composable get() = LocalColors.current
    val type: EditorType @Composable get() = LocalType.current
}

/**
 * The editor's theme: the base a program's look goes on top of. It sizes and keys each window and draws in the colours
 * and type a program provides around it ([LocalColors], [LocalType]), never its own over them: a program's style is its
 * own in every window, popup, menu and dialog (the standard colours only where a program provides none).
 */
@Composable
fun EditorTheme(content: @Composable () -> Unit) {
    // Each window's theme draws it at the interface size; a theme within one, already drawn so, keeps it.
    val current = LocalDensity.current
    val enclosing = LocalWindowDensities.current
    val window = if (enclosing != null && current == enclosing.drawn) enclosing.window else current
    val drawn = Density(window.density * LocalInterfaceSize.current, window.fontScale)
    // The base, never over what a program put on top of it: the colours and type it provides around its windows
    // (LocalColors, LocalType) hold in every window, popup and dialog the theme draws; the standard ones where it
    // provides none.
    val colors = LocalColors.current
    val type = LocalType.current
    // The interface's signs ready wherever its text lacks them, before its text needs them (symbolFamily).
    val fonts = LocalFontFamilyResolver.current
    LaunchedEffect(fonts) { symbolFamily?.let { runCatching { fonts.preload(it) } } }
    // Each window's own text keys: the one its frame provides, else its own.
    val given = LocalTextFocus.current
    val text = if (enclosing == null) given ?: androidx.compose.runtime.remember { TextFocus() } else given
    if (enclosing == null) WindowTextFocus(text!!)
    CompositionLocalProvider(
        LocalTextFocus provides text,
        LocalColors provides colors,
        LocalType provides type,
        LocalWindowDensities provides WindowDensities(window, drawn),
        LocalDensity provides drawn,
        androidx.compose.foundation.LocalScrollbarStyle provides androidx.compose.foundation.ScrollbarStyle(
            minimalHeight = 24.dp,
            thickness = 6.dp,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(3.dp),
            hoverDurationMillis = 150,
            unhoverColor = colors.borderStrong,
            hoverColor = colors.textMuted,
        ),
    ) {
        // A window's own theme hears every press in it: one away from a name being typed ends it ([TextFocus.pressed]).
        // The box lays its content out as the window does, one over another at the window's size; a theme within a
        // window adds nothing, so what it holds stays laid out by what holds it.
        // The words its fields lay out, shared between them at the size it draws at.
        val density = LocalDensity.current
        val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
        val words = rememberDrawnLabels(FIELD_WORDS)
        CompositionLocalProvider(
            LocalFieldWords provides androidx.compose.runtime.remember(density, direction, words) { FieldWords(density, direction, words) },
            // The icons it shows, each made ready once for every place that shows it at one size.
            LocalIconPainters provides androidx.compose.runtime.remember(density, direction) { IconPainters(density, direction) },
        ) {
            if (enclosing == null) androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.pressesEndFields(text!!).keysEnter(text), propagateMinConstraints = true) { SystemDoubleClickTime(content) }
            else content()
        }
    }
}

/** [text] as its window's while the window shows, and the one the keys are in while the window has the keyboard. */
@Composable
private fun WindowTextFocus(text: TextFocus) {
    androidx.compose.runtime.DisposableEffect(text) {
        TextFocus.shows(text)
        onDispose { TextFocus.hides(text) }
    }
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(text, focused) { if (focused) TextFocus.keysIn(text) }
}

/** Each key pressed in the window, before anything in it sees the key: the keys are in [text]'s window. */
private fun androidx.compose.ui.Modifier.keysEnter(text: TextFocus): androidx.compose.ui.Modifier =
    onPreviewKeyEvent {
        TextFocus.keysIn(text)
        false
    }

/** How large the editor draws its interface, as a share of the size the system sets; the preferences set it. */
val LocalInterfaceSize = compositionLocalOf { 1f }

/** A window's own density, and the density the theme draws it with at the interface size. */
private data class WindowDensities(val window: Density, val drawn: Density)

private val LocalWindowDensities = compositionLocalOf<WindowDensities?> { null }

/**
 * What a window of its own holds, composed within another's composition, as a dialog opened from a window is: its theme
 * is a window's, at its own density and with its own text keys ([TextFocus]), never the other window's.
 */
@Composable
fun WindowOfItsOwn(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalWindowDensities provides null, LocalTextFocus provides null, content = content)
}

/** The window's own density, whatever the interface size: what converts to and from screen units. */
@Composable
fun windowDensity(): Density = LocalWindowDensities.current?.window ?: LocalDensity.current

/**
 * Lays out [content] at the window's own density, as views of other toolkits embedded in it need, sized in screen
 * units: Swing panels holding the engine's views.
 */
@Composable
fun AtWindowDensity(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides windowDensity(), content = content)
}

/** [size] at the interface size: windows open as large as their content is drawn. */
@Composable
fun scaled(size: androidx.compose.ui.unit.DpSize): androidx.compose.ui.unit.DpSize = size * LocalInterfaceSize.current

/** How many of its fields' and labels' words a theme keeps laid out. */
private const val FIELD_WORDS = 1024

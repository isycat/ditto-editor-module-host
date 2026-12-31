package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.BehindPopups
import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.ditto.DittoColors
import com.isycat.compose.ditto.DittoFonts
import com.isycat.compose.ditto.DittoSizes
import com.isycat.compose.ditto.DittoTheme
import com.isycat.compose.ditto.Layers
import com.isycat.compose.ditto.LocalLayers
import com.isycat.compose.ditto.LocalSigns
import com.isycat.compose.ditto.LocalTypedIn
import com.isycat.compose.ditto.SignFont
import com.isycat.compose.ditto.TabLook
import com.isycat.compose.ditto.carriedFonts
import toolkit.text.Languages

/**
 * The colours the interface draws in, by what they are for: the ditto design's own ([DarkColors]). A program that has not
 * moved to them yet gives its own through [LocalColors], and the design's parts take those over ([inDitto]).
 */
@Immutable
class EditorColors(
    val window: Color = DarkColors.surface,
    val panel: Color = DarkColors.surfaceLow,
    val panelRaised: Color = DarkColors.surfaceContainer,
    val header: Color = DarkColors.surfaceContainer,
    val field: Color = DarkColors.surfaceLowest,
    val fieldHover: Color = DarkColors.surfaceLowest,
    val border: Color = DarkColors.outlineVariant,
    val borderStrong: Color = DarkColors.outline,
    val hover: Color = DarkColors.surfaceHigh,
    val pressed: Color = DarkColors.surfaceHighest,
    val text: Color = DarkColors.onSurface,
    val textSecondary: Color = DarkColors.onSurfaceVariant,
    /** Hints, shortcuts and details: readable at small sizes, 4.5:1 or more on every panel. */
    val textMuted: Color = DarkColors.onSurfaceVariant,
    /** What cannot be used now: disabled controls and menu items, dimmer than anything that informs. */
    val textDisabled: Color = DarkColors.onSurface.copy(alpha = 0.38f),
    val accent: Color = DarkColors.primary,
    val accentStrong: Color = DarkColors.primary,
    val selection: Color = DarkColors.secondaryContainer,
    val selectionInactive: Color = DarkColors.surfaceHighest,
    val focus: Color = DarkColors.primary,
    val axisX: Color = DarkColors.axisX,
    val axisY: Color = DarkColors.axisY,
    val axisZ: Color = DarkColors.axisZ,
    val warning: Color = DarkColors.warning,
    val error: Color = DarkColors.error,
    val success: Color = DarkColors.success,
    /** Prefab instances and what they make, and what was changed on them. */
    val prefab: Color = DarkColors.tertiary,
    val play: Color = DarkColors.success,
    /** Tints the whole frame while the game runs, so play mode is unmistakable. */
    val playTint: Color = Color(0xFF2E7D5B),
    val shadow: Color = Color(0x80000000),
    val scrim: Color = DarkColors.scrim,
)

/** The design's colours, which a window whose program provides none is drawn in. */
private val StandardColors = EditorColors()

/**
 * These colours for the design's own parts. Each part's colour is the design's but where the program names another than the
 * standard one for it: a program changes what it names and nothing else, and one that names the design's own values, as a
 * copy of its list does, looks as one that names none. What floats, and a dialog, stand on [panel]'s ground.
 */
internal fun EditorColors.inDitto(): DittoColors {
    val standard = StandardColors
    if (this === standard) return DarkColors
    fun of(named: EditorColors.() -> Color, design: Color): Color = named().let { if (it == standard.named()) design else it }
    return with(DarkColors) {
        copy(
            primary = of({ accent }, primary), lineTool = of({ accent }, lineTool), accentText = of({ accent }, accentText),
            primaryContainer = of({ selection }, primaryContainer), secondaryContainer = of({ selection }, secondaryContainer),
            onPrimaryContainer = of({ text }, onPrimaryContainer), onSecondaryContainer = of({ text }, onSecondaryContainer),
            surface = of({ window }, surface), surfaceLow = of({ panel }, surfaceLow), surfaceContainer = of({ header }, surfaceContainer),
            surfaceLowest = of({ field }, surfaceLowest), surfaceHigh = of({ hover }, surfaceHigh), surfaceHighest = of({ pressed }, surfaceHighest),
            glass = of({ panel }, glass).copy(alpha = glass.alpha), dialog = of({ panel }, dialog).copy(alpha = dialog.alpha), card = of({ panelRaised }, card),
            onSurface = of({ text }, onSurface), onSurfaceVariant = of({ textSecondary }, onSurfaceVariant),
            outline = of({ borderStrong }, outline), outlineVariant = of({ border }, outlineVariant), line = of({ border }, line),
            axisX = of({ axisX }, axisX), axisY = of({ axisY }, axisY), axisZ = of({ axisZ }, axisZ),
            warning = of({ warning }, warning), error = of({ error }, error), success = of({ success }, success), scrim = of({ scrim }, scrim),
        )
    }
}

/**
 * The families the interface writes in: Roboto Flex, JetBrains Mono for keys and paths and Source Code Pro for code. The
 * desktop's JVM reads them from its class path; a page fetches them as it starts and a native program reads them from
 * beside itself before its first frame ([useDittoFonts]). The system's own where they are not there.
 */
var interfaceFonts: DittoFonts by mutableStateOf(carriedFonts() ?: DittoFonts.System)
    private set

/** The family the interface's text is in. */
val interfaceFamily: FontFamily get() = interfaceFonts.sans

/** Gives the interface the design's fonts, [read] giving the bytes of each of [DittoFonts.files]. */
fun useDittoFonts(read: (file: String) -> ByteArray) {
    interfaceFonts = DittoFonts.of(read)
}

/**
 * The signs the interface writes: arrows, a key's signs (⌘ ⇧ ⌥), pointers, minus, checks. The toolkit carries them
 * (Toolkit Symbols, fonts/toolkit-symbols.ttf) and the interface's text draws them from it ([signed]), ahead of the
 * text's own font, on the desktop as on a page: never from whatever font the system has (Segoe UI's own arrows on
 * Windows), nor one a page would fetch.
 */
internal val symbolFamily: FontFamily? get() = symbolsMade ?: symbolFont()?.let { FontFamily(it) }?.also { symbolsMade = it }

// Kept once there is one: a page's comes after its first text may have asked for it.
private var symbolsMade: FontFamily? = null

/** Toolkit Symbols, as the platform reads it: from the classpath on the desktop, from beside the page on a page. */
internal expect fun symbolFont(): Font?

private fun style(family: FontFamily, size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** The interface's text by what it is for, in the ditto design's sizes ([com.isycat.compose.ditto.DittoType]). */
@Immutable
class EditorType(
    val family: FontFamily = interfaceFamily,
    val body: TextStyle = style(family, 13, 18),
    val label: TextStyle = style(family, 13, 18),
    val small: TextStyle = style(family, 11, 14),
    val heading: TextStyle = style(family, 12, 16, FontWeight.SemiBold),
    val title: TextStyle = style(family, 22, 28, FontWeight.SemiBold),
    val display: TextStyle = style(family, 28, 34, FontWeight.Medium),
    val mono: TextStyle = style(interfaceFonts.mono, 12, 16),
)

/** Sizes shared by every control, so rows line up across panels: the ditto design's, one for each part. */
object Metrics {
    val rowHeight = DittoSizes.Desktop.row
    val fieldHeight = DittoSizes.Desktop.control
    val headerHeight = 36.dp
    val toolbarHeight = 40.dp
    val radius = DittoSizes.Desktop.fieldRadius
    val panelPadding = DittoSizes.Desktop.padding
    val indent = DittoSizes.Desktop.indent

    /** A row's label column where English is shown; [forWords] in any other language. */
    val labelWidth = DittoSizes.Desktop.label

    /** The least a row's label is given, however narrow the panel (docs/ux-standards.md I13). */
    val labelMinWidth = 72.dp

    val iconSize = DittoSizes.Desktop.smallIcon
}

/**
 * This width, chosen for English words, as wide as the language shown needs for its own ([toolkit.text.Language.room]):
 * the same in English, a quarter wider in German.
 */
fun Dp.forWords(): Dp = this * Languages.current.room

val LocalColors = staticCompositionLocalOf { StandardColors }

/** The interface's text: a program's own where it gives one, else the design's, in the fonts there are now however often those were read. */
val LocalType: ProvidableCompositionLocal<EditorType> = compositionLocalWithComputedDefaultOf { StandardType.now }

/** The design's own type, made once for the fonts there are now. */
private object StandardType {
    private var made: Pair<DittoFonts, EditorType>? = null
    val now: EditorType get() = made?.takeIf { it.first === interfaceFonts }?.second ?: EditorType().also { made = interfaceFonts to it }
}

/** How every window's document tabs and dialogs look, as the person's interface settings say (toolkit.appshell.InterfaceSettings, which every program shares). */
object InterfaceLook {
    /** How the tab in front is marked. */
    var tabs: TabLook by toolkit.text.processStateOf(TabLook.Filled)

    /** Whether dialogs blur what lies behind them. */
    var blurDialogs: Boolean by toolkit.text.processStateOf(true)

    /** Whether panels are see-through, or solid. */
    var seeThroughPanels: Boolean by toolkit.text.processStateOf(true)

    /** Whether the parts have the design's sizes for a phone, in every window of the program: settled as it opens ([opens]). */
    var touch: Boolean by toolkit.text.processStateOf(false)
        private set

    /**
     * The program opens in a window [width] wide: under 600 it has the design's sizes for a phone, else those for a desktop,
     * whatever device it is on and whatever points at it. Those stay however the window is resized. Each of the frame's
     * windows and pages says this itself; a program never does.
     */
    fun opens(width: androidx.compose.ui.unit.Dp) {
        settled = true
        touch = width < 600.dp
    }

    /** As [opens], for a window that may be the program's first, as its project browser: nothing where one has settled it. */
    fun opensFirst(width: androidx.compose.ui.unit.Dp) {
        if (!settled) opens(width)
    }

    private var settled = false
}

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
    if (enclosing == null) ReadersPlaces(LocalInterfaceSize.current)
    val over = LocalDialogsOver.current
    androidx.compose.runtime.SideEffect { text?.over = over }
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
            // The design's parts, in the program's colours and fonts. A theme within a window has its window's.
            if (enclosing == null) DittoTheme(
                fonts = if (type === StandardType.now) interfaceFonts else DittoFonts(type.family, type.family, type.family, type.mono.fontFamily ?: interfaceFonts.mono, interfaceFonts.code),
                blurDialogs = InterfaceLook.blurDialogs,
                seeThroughPanels = InterfaceLook.seeThroughPanels,
                words = DittoWordsInLanguage,
                touch = InterfaceLook.touch,
                colors = androidx.compose.runtime.remember(colors) { colors.inDitto() },
            ) { DittoPopups { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.pressesEndFields(text!!).keysEnter(text), propagateMinConstraints = true) { SystemDoubleClickTime { TypedInOrder { if (LocalInDialog.current) content() else BehindPopups(content = content) } } } } }
            else content()
        }
    }
}

/** A popup hears the window's own keys as they are where it opens: a window sets them inside the theme. */
private val DittoLayers = Layers(frame = { PlacedPopup(it) }, keysThere = { LocalLayerKeys.current })

/**
 * What the design's popups in [content] need of the toolkit: the window's own keys before a menu has them
 * ([LocalLayerKeys]), their places kept for what the system draws over the interface ([PlacedPopup]), and the
 * interface's signs from its own font.
 */
@Composable
private fun DittoPopups(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLayers provides DittoLayers,
        LocalTypedIn provides PartTypedIn,
        LocalSigns provides signFont,
        content = content,
    )
}

private val signFont: SignFont? get() = signsMade ?: symbolFamily?.let { SignFont(it, SIGNS) }?.also { signsMade = it }

private var signsMade: SignFont? = null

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
    CompositionLocalProvider(LocalWindowDensities provides null, LocalTextFocus provides null, LocalDialogsOver provides null, LocalInDialog provides false, content = content)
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

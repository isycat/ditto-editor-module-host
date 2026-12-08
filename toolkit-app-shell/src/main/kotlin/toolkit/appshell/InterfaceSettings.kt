package toolkit.appshell

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import java.util.Locale
import toolkit.files.Preferences
import toolkit.text.Language
import toolkit.text.Languages
import toolkit.text.addDirectory
import toolkit.text.addShipped
import toolkit.text.loc
import toolkit.ui.Checkbox
import toolkit.ui.Dropdown
import toolkit.ui.PreferenceRow

/**
 * How every program draws its interface, as the person chose it in any of them: kept in [store], the
 * preferences the programs share ([Preferences.shared]), so a size chosen in the editor holds in the IDE too. Without a
 * store, as in tests, the defaults hold for the session.
 */
class InterfaceSettings(private val store: Preferences?) {
    /** How large the interface is drawn, as a share of the size the system sets: 1 draws it as set. */
    var interfaceSize: Double by mutableStateOf(store?.read(SIZE_KEY)?.trim()?.toDoubleOrNull()?.takeIf { it in INTERFACE_SIZES } ?: DEFAULT_INTERFACE_SIZE)
        private set

    /** Whether the window's own buttons, in its title bar, stand as far apart as Windows spaces its own, or closer. */
    var wideWindowButtons: Boolean by mutableStateOf(store?.read(WIDE_KEY)?.trim()?.toBooleanStrictOrNull() ?: DEFAULT_WIDE_WINDOW_BUTTONS)
        private set

    /** Whether windows show the search bar in their title bars ([toolkit.ui.SearchBar]); its keys search either way. */
    var searchBar: Boolean by mutableStateOf(store?.read(SEARCH_BAR_KEY)?.trim()?.toBooleanStrictOrNull() ?: DEFAULT_SEARCH_BAR)
        private set

    /** The language the interface shows its text in, by its code ([Language.code]), or null for the system's ([shownLanguage]). */
    var language: String? by mutableStateOf(store?.read(LANGUAGE_KEY)?.trim()?.ifEmpty { null })
        private set

    init {
        // A program's own settings (not a test's, which keeps none) choose the language every window in the process shows.
        if (store != null) {
            loadCatalogs(store.directory.parent.resolve("languages"))
            Languages.current = shownLanguage
            toolkit.ui.SearchBar.shown = searchBar
        }
    }

    /** The language shown: the one chosen, else the system's where there is a translation into it, else English. */
    val shownLanguage: Language get() = language?.let(Languages::named) ?: systemLanguage

    /** Shows the interface in the language [code] names, or the system's where null; every window of the process shows it at once, other programs as they next start. */
    fun chooseLanguage(code: String?) {
        language = code
        store?.write(LANGUAGE_KEY, code.orEmpty())
        Languages.current = shownLanguage
    }

    /** Draws the interface at [size], one of [INTERFACE_SIZES]. */
    fun chooseInterfaceSize(size: Double) {
        interfaceSize = size
        store?.write(SIZE_KEY, size.toString())
    }

    fun chooseWideWindowButtons(wide: Boolean) {
        wideWindowButtons = wide
        store?.write(WIDE_KEY, wide.toString())
    }

    /** Shows or hides the search bar in every window of the process; other programs follow as they next start. */
    fun chooseSearchBar(shown: Boolean) {
        searchBar = shown
        store?.write(SEARCH_BAR_KEY, shown.toString())
        toolkit.ui.SearchBar.shown = shown
    }

    /** Moves the interface size [steps] sizes up, or down when negative, as Ctrl and = or - do. */
    fun stepInterfaceSize(steps: Int) {
        val at = INTERFACE_SIZES.indexOf(interfaceSize).takeIf { it >= 0 } ?: INTERFACE_SIZES.indexOf(1.0)
        chooseInterfaceSize(INTERFACE_SIZES[(at + steps).coerceIn(0, INTERFACE_SIZES.lastIndex)])
    }

    /** Whether any differs from the defaults. */
    val changed: Boolean get() = interfaceSize != DEFAULT_INTERFACE_SIZE || wideWindowButtons != DEFAULT_WIDE_WINDOW_BUTTONS || searchBar != DEFAULT_SEARCH_BAR || language != null

    /** Each back as the defaults. */
    fun reset() {
        chooseLanguage(null)
        chooseInterfaceSize(DEFAULT_INTERFACE_SIZE)
        chooseWideWindowButtons(DEFAULT_WIDE_WINDOW_BUTTONS)
        chooseSearchBar(DEFAULT_SEARCH_BAR)
    }

    companion object {
        const val DEFAULT_INTERFACE_SIZE = 1.0
        const val DEFAULT_WIDE_WINDOW_BUTTONS = false
        const val DEFAULT_SEARCH_BAR = true

        /** The interface sizes on offer, as shares of the size the system sets. */
        val INTERFACE_SIZES = listOf(0.8, 0.9, 1.0, 1.1, 1.25, 1.5, 1.75, 2.0)

        private const val SIZE_KEY = "interface-size"
        private const val LANGUAGE_KEY = "language"

        /** The system's language where there is a translation into it, else English. */
        val systemLanguage: Language get() = Languages.closest(Locale.getDefault().toLanguageTag())

        /** Whether the translations are read: once a process, by the first settings a program keeps. */
        private var loaded = false

        /**
         * Reads every translation: those each jar ships, then the person's own in [dir] (`languages` beside the shared
         * preferences, in the product's directory), which a translator's file there can add to or correct.
         */
        @Synchronized
        private fun loadCatalogs(dir: java.nio.file.Path) {
            if (loaded) return
            loaded = true
            Languages.addShipped()
            for ((file, why) in Languages.addDirectory(dir)) System.err.println("Part of the translation $file does not read, and is left out: $why")
        }
        private const val WIDE_KEY = "wide-window-buttons"
        private const val SEARCH_BAR_KEY = "search-bar"
    }
}

/**
 * The Interface section's rows every program's General page has: the language, the interface size (which the keyboard
 * changes too), the window buttons' spacing and the search bar.
 */
@Composable
fun InterfaceRows(settings: InterfaceSettings) {
    fun sizeName(size: Double) = if (size == 1.0) "{percent}% (follows the system)".loc("percent" to (size * 100).toInt()) else "{percent}%".loc("percent" to (size * 100).toInt())
    fun onOff(on: Boolean) = if (on) "on".loc else "off".loc
    PreferenceRow(
        "Language".loc, "The language the interface shows its text in; System follows the computer's where there is a translation into it".loc,
        settings.language != null, languageName(null), { settings.chooseLanguage(null) },
    ) {
        LanguageDropdown(settings, Modifier.weight(1f))
    }
    PreferenceRow(
        "Interface size".loc, "How large the interface draws its text and controls; the keyboard changes it too (Preferences ▸ Keyboard)".loc,
        settings.interfaceSize != InterfaceSettings.DEFAULT_INTERFACE_SIZE, sizeName(InterfaceSettings.DEFAULT_INTERFACE_SIZE),
        { settings.chooseInterfaceSize(InterfaceSettings.DEFAULT_INTERFACE_SIZE) },
    ) {
        Dropdown(settings.interfaceSize, InterfaceSettings.INTERFACE_SIZES, ::sizeName, settings::chooseInterfaceSize, Modifier.weight(1f))
    }
    PreferenceRow(
        "Wide window buttons".loc, "Minimise, maximise and close stand as far apart as Windows spaces its own; off, they sit closer together".loc,
        settings.wideWindowButtons != InterfaceSettings.DEFAULT_WIDE_WINDOW_BUTTONS, onOff(InterfaceSettings.DEFAULT_WIDE_WINDOW_BUTTONS),
        { settings.chooseWideWindowButtons(InterfaceSettings.DEFAULT_WIDE_WINDOW_BUTTONS) },
    ) {
        Checkbox(settings.wideWindowButtons, settings::chooseWideWindowButtons)
        Spacer(Modifier.weight(1f))
    }
    PreferenceRow(
        "Search bar".loc, "The search box in the title bar; off, its keys still open search (Preferences ▸ Keyboard)".loc,
        settings.searchBar != InterfaceSettings.DEFAULT_SEARCH_BAR, onOff(InterfaceSettings.DEFAULT_SEARCH_BAR),
        { settings.chooseSearchBar(InterfaceSettings.DEFAULT_SEARCH_BAR) },
    ) {
        Checkbox(settings.searchBar, settings::chooseSearchBar)
        Spacer(Modifier.weight(1f))
    }
}

/** A language by its [code] as the dropdown names it: in its own words, or for null the system's, which it follows. */
private fun languageName(code: String?): String =
    code?.let { Languages.named(it)?.name ?: it } ?: "System ({language})".loc("language" to InterfaceSettings.systemLanguage.name)

/**
 * The interface language's choice, as Preferences and a program's start page offer it: each window of the process
 * shows the language chosen at once, and the program starts in it from then on. A [leading] icon marks it where no
 * row names it.
 */
@Composable
fun LanguageDropdown(settings: InterfaceSettings, modifier: Modifier = Modifier, leading: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Dropdown(settings.language, listOf(null) + Languages.available.map { it.code }, ::languageName, settings::chooseLanguage, modifier, leading = leading)
}

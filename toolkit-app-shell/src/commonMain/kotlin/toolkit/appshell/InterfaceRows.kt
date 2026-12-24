package toolkit.appshell

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import toolkit.text.Languages
import toolkit.text.loc
import toolkit.ui.Dropdown
import toolkit.ui.PreferenceRow
import toolkit.ui.Switch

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
        Spacer(Modifier.weight(1f))
        Switch(settings.wideWindowButtons, settings::chooseWideWindowButtons, "Wide window buttons".loc)
    }
    PreferenceRow(
        "Search bar".loc, "The search box in the title bar; off, its keys still open search (Preferences ▸ Keyboard)".loc,
        settings.searchBar != InterfaceSettings.DEFAULT_SEARCH_BAR, onOff(InterfaceSettings.DEFAULT_SEARCH_BAR),
        { settings.chooseSearchBar(InterfaceSettings.DEFAULT_SEARCH_BAR) },
    ) {
        Spacer(Modifier.weight(1f))
        Switch(settings.searchBar, settings::chooseSearchBar, "Search bar".loc)
    }
    PreferenceRow(
        "Keep unsaved work".loc, "Periodically copies unsaved documents against a crash; off, unsaved work waits for Save alone".loc,
        settings.keepUnsavedWork != InterfaceSettings.DEFAULT_KEEP_UNSAVED_WORK, onOff(InterfaceSettings.DEFAULT_KEEP_UNSAVED_WORK),
        { settings.chooseKeepUnsavedWork(InterfaceSettings.DEFAULT_KEEP_UNSAVED_WORK) },
    ) {
        Spacer(Modifier.weight(1f))
        Switch(settings.keepUnsavedWork, settings::chooseKeepUnsavedWork, "Keep unsaved work".loc)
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

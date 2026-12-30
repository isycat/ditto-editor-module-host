package toolkit.appshell

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.BarFill
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.TabLook
import com.isycat.compose.ditto.asSettingWide
import toolkit.text.Languages
import toolkit.text.loc
import toolkit.ui.Dropdown
import toolkit.ui.Switch

/**
 * The Interface section every program's General page starts with: the language, the interface size (which the keyboard
 * changes too), the window buttons' spacing and the search bar.
 */
fun interfaceSection(settings: InterfaceSettings): SettingsSection {
    fun sizeName(size: Double) = if (size == 1.0) "{percent}% (follows the system)".loc("percent" to (size * 100).toInt()) else "{percent}%".loc("percent" to (size * 100).toInt())
    return SettingsSection("Interface".loc, listOf(
        Setting(
            "Language".loc, "The language the interface shows its text in; System follows the computer's where there is a translation into it".loc,
            default = languageName(null).takeIf { settings.language != null }, onDefault = { settings.chooseLanguage(null) },
        ) { LanguageDropdown(settings, Modifier.asSettingWide()) },
        Setting(
            "Interface size".loc, "How large the interface draws its text and controls; the keyboard changes it too (Preferences ▸ Keyboard)".loc,
            default = sizeName(InterfaceSettings.DEFAULT_INTERFACE_SIZE).takeIf { settings.interfaceSize != InterfaceSettings.DEFAULT_INTERFACE_SIZE },
            onDefault = { settings.chooseInterfaceSize(InterfaceSettings.DEFAULT_INTERFACE_SIZE) },
        ) { Dropdown(settings.interfaceSize, InterfaceSettings.INTERFACE_SIZES, ::sizeName, settings::chooseInterfaceSize, Modifier.asSettingWide()) },
        choiceSetting(
            "Selected tab".loc, "How the document in front is marked among the tabs: filled with its page's colour, or underlined".loc,
            listOf(TabLook.Filled to "Filled".loc, TabLook.Underlined to "Underlined".loc), settings.tabLook, InterfaceSettings.DEFAULT_TAB_LOOK, settings::chooseTabLook,
        ),
        choiceSetting(
            "Action bar".loc, "Slick keeps the action bar to its tools. Clicky adds buttons for hide, isolate and delete.".loc,
            listOf(BarFill.Slick to "Slick".loc, BarFill.Clicky to "Clicky".loc), settings.actionBar, InterfaceSettings.DEFAULT_ACTION_BAR, settings::chooseActionBar,
        ),
        switchSetting(
            "Blur dialog backgrounds".loc, "Dialogs blur what lies behind them; off, they stand on a ground almost solid".loc,
            settings.blurDialogs, InterfaceSettings.DEFAULT_BLUR_DIALOGS, settings::chooseBlurDialogs,
        ),
        seeThroughSetting(settings),
        switchSetting(
            "Wide window buttons".loc, "Minimise, maximise and close stand as far apart as Windows spaces its own; off, they sit closer together".loc,
            settings.wideWindowButtons, InterfaceSettings.DEFAULT_WIDE_WINDOW_BUTTONS, settings::chooseWideWindowButtons,
        ),
        switchSetting(
            "Search bar".loc, "The search box in the title bar; off, its keys still open search (Preferences ▸ Keyboard)".loc,
            settings.searchBar, InterfaceSettings.DEFAULT_SEARCH_BAR, settings::chooseSearchBar,
        ),
    ))
}

/** Whether panels are see-through. In Contrast, whose panels are always solid, it is off and can't be changed. */
private fun seeThroughSetting(settings: InterfaceSettings): Setting = Setting(
    "See-through panels".loc, "Panels let a little of the view behind them through; off, they are solid".loc,
    default = "on".loc.takeIf { !settings.seeThroughPanels }, onDefault = { settings.chooseSeeThroughPanels(InterfaceSettings.DEFAULT_SEE_THROUGH_PANELS) },
) {
    // The one look whose dialogs are solid too.
    val contrast = Ditto.colors.dialog.alpha == 1f
    Switch(settings.seeThroughPanels && !contrast, settings::chooseSeeThroughPanels, "See-through panels".loc, enabled = !contrast, why = if (contrast) "Always solid in Contrast".loc else "")
}

/** The Files section every program's General page has after [interfaceSection]: whether unsaved work is kept against a crash. */
fun filesSection(settings: InterfaceSettings): SettingsSection = SettingsSection("Files".loc, listOf(
    switchSetting(
        "Keep unsaved work".loc, "Periodically copies unsaved documents against a crash; off, unsaved work waits for Save alone".loc,
        settings.keepUnsavedWork, InterfaceSettings.DEFAULT_KEEP_UNSAVED_WORK, settings::chooseKeepUnsavedWork,
    ),
))

/** A setting that is [on] or off, by its switch, close behind its [name]; [about] says what it does, and [default] is where it starts. */
fun switchSetting(name: String, about: String, on: Boolean, default: Boolean, choose: (Boolean) -> Unit): Setting =
    Setting(name, about, default = (if (default) "on".loc else "off".loc).takeIf { on != default }, onDefault = { choose(default) }) { Switch(on, choose, name) }

/** A setting that is one of a few [choices], each by its name, all in sight; [about] says what it does, and [default] is where it starts. */
fun <T> choiceSetting(name: String, about: String, choices: List<Pair<T, String>>, chosen: T, default: T, choose: (T) -> Unit): Setting =
    Setting(name, about, default = choices.firstOrNull { it.first == default }?.second.takeIf { chosen != default }, onDefault = { choose(default) }) {
        ButtonGroup(choices.map { (value, text) -> Choice(value, text) }, chosen, choose)
    }

/** [interfaceSection]'s and [filesSection]'s rows, for a page with a layout of its own. */
@Composable
fun InterfaceRows(settings: InterfaceSettings) {
    for (setting in interfaceSection(settings).settings + filesSection(settings).settings) {
        PropertyRow(setting.name, changed = setting.default, onBack = setting.onDefault, tip = setting.about, onPage = true, value = setting.value)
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

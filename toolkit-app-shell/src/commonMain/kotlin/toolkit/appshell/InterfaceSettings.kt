package toolkit.appshell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.files.Preferences
import toolkit.text.Language
import toolkit.text.Languages
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * How every program draws its interface, as the person chose it in any of them: kept in [store], the
 * preferences the programs share ([Preferences.shared]), so a size chosen in the editor holds in the IDE too. Without a
 * store, as in tests, the defaults hold for the session.
 */
@OptIn(ExperimentalAtomicApi::class)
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

    /** Whether the host keeps copies of unsaved documents against a crash ([DEFAULT_KEEP_UNSAVED_WORK]). */
    var keepUnsavedWork: Boolean by mutableStateOf(store?.read(KEEP_UNSAVED_WORK_KEY)?.trim()?.toBooleanStrictOrNull() ?: DEFAULT_KEEP_UNSAVED_WORK)
        private set

    /** Each who listens ([onKeepUnsavedWorkChanged]), in a list that never changes: another takes its place, from any thread. */
    private val keepUnsavedWorkListeners = AtomicReference<List<Listener>>(emptyList())

    private class Listener(val heard: (Boolean) -> Unit)

    /** The language the interface shows its text in, by its code ([Language.code]), or null for the system's ([shownLanguage]). */
    var language: String? by mutableStateOf(store?.read(LANGUAGE_KEY)?.trim()?.ifEmpty { null })
        private set

    init {
        // A program's own settings (not a test's, which keeps none) choose the language every window in the process shows.
        if (store != null) {
            loadCatalogs(store)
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

    /** Keeps or stops keeping copies of unsaved documents against a crash. */
    fun chooseKeepUnsavedWork(keep: Boolean) {
        val changed = keepUnsavedWork != keep
        keepUnsavedWork = keep
        store?.write(KEEP_UNSAVED_WORK_KEY, keep.toString())
        if (changed) for (listener in keepUnsavedWorkListeners.load()) listener.heard(keep)
    }

    /**
     * Runs [listener] whenever [keepUnsavedWork] changes, on the thread that changes it; returns a function that stops
     * listening. Both from any thread. These settings hold [listener], and all it holds, until it stops.
     */
    fun onKeepUnsavedWorkChanged(listener: (Boolean) -> Unit): () -> Unit {
        val added = Listener(listener)
        changeListeners { it + added }
        return { changeListeners { it - added } }
    }

    private inline fun changeListeners(change: (List<Listener>) -> List<Listener>) {
        while (true) {
            val now = keepUnsavedWorkListeners.load()
            if (keepUnsavedWorkListeners.compareAndSet(now, change(now))) return
        }
    }

    /** Moves the interface size [steps] sizes up, or down when negative, as Ctrl and = or - do. */
    fun stepInterfaceSize(steps: Int) {
        val at = INTERFACE_SIZES.indexOf(interfaceSize).takeIf { it >= 0 } ?: INTERFACE_SIZES.indexOf(1.0)
        chooseInterfaceSize(INTERFACE_SIZES[(at + steps).coerceIn(0, INTERFACE_SIZES.lastIndex)])
    }

    /** Whether any differs from the defaults. */
    val changed: Boolean get() = interfaceSize != DEFAULT_INTERFACE_SIZE || wideWindowButtons != DEFAULT_WIDE_WINDOW_BUTTONS || searchBar != DEFAULT_SEARCH_BAR || keepUnsavedWork != DEFAULT_KEEP_UNSAVED_WORK || language != null

    /** Each back as the defaults. */
    fun reset() {
        chooseLanguage(null)
        chooseInterfaceSize(DEFAULT_INTERFACE_SIZE)
        chooseWideWindowButtons(DEFAULT_WIDE_WINDOW_BUTTONS)
        chooseSearchBar(DEFAULT_SEARCH_BAR)
        chooseKeepUnsavedWork(DEFAULT_KEEP_UNSAVED_WORK)
    }

    companion object {
        const val DEFAULT_INTERFACE_SIZE = 1.0
        const val DEFAULT_WIDE_WINDOW_BUTTONS = false
        const val DEFAULT_SEARCH_BAR = true
        const val DEFAULT_KEEP_UNSAVED_WORK = true

        /** The interface sizes on offer, as shares of the size the system sets. */
        val INTERFACE_SIZES = listOf(0.8, 0.9, 1.0, 1.1, 1.25, 1.5, 1.75, 2.0)

        private const val SIZE_KEY = "interface-size"
        private const val LANGUAGE_KEY = "language"

        /** The system's language where there is a translation into it, else English. */
        val systemLanguage: Language get() = Languages.closest(systemLanguageTag)

        private const val WIDE_KEY = "wide-window-buttons"
        private const val SEARCH_BAR_KEY = "search-bar"
        private const val KEEP_UNSAVED_WORK_KEY = "keep-unsaved-work"
    }
}

/**
 * Reads every translation once a process, as the first settings a program keeps start: those shipped, then on the
 * desktop the person's own beside [store].
 */
internal expect fun loadCatalogs(store: Preferences)

/** The system's language, as a BCP 47 tag. */
internal expect val systemLanguageTag: String

package toolkit.appshell

import java.util.Locale
import toolkit.files.Preferences
import toolkit.text.Languages
import toolkit.text.addDirectory
import toolkit.text.addShipped

/** Whether the translations are read: once a process, by the first settings a program keeps. */
private var loaded = false

/**
 * Reads every translation: those each jar ships, then the person's own in `languages` beside the shared preferences, in
 * the product's directory, which a translator's file there can add to or correct.
 */
@Synchronized
internal actual fun loadCatalogs(store: Preferences) {
    if (loaded) return
    loaded = true
    val dir = store.directory.parent.resolve("languages")
    Languages.addShipped()
    for ((file, why) in Languages.addDirectory(dir)) System.err.println("Part of the translation $file does not read, and is left out: $why")
}

internal actual val systemLanguageTag: String get() = Locale.getDefault().toLanguageTag()

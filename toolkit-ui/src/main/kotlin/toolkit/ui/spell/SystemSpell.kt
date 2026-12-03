package toolkit.ui.spell

import org.lwjgl.system.Platform

/** The spell checker this system has: Windows' and macOS' own, else the libraries a Linux desktop installs. */
internal object SystemSpell {
    fun find(): SpellChecker? = runCatching {
        when (Platform.get()) {
            Platform.WINDOWS -> WindowsChecker.open()
            Platform.MACOSX -> MacChecker.open()
            else -> LibrarySpell.find()
        }
    }.getOrNull()
}

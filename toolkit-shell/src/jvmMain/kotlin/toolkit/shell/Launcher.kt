package toolkit.shell

import toolkit.files.FilePath

/**
 * The program people start this app by, where a launcher of its own started it: the single file it ships as
 * ([singleFile]), never the directory that file unpacked, which a new version replaces; else the app directory's launcher,
 * which names itself (`jpackage.app-path`: jpackage's, or on Linux the toolkit's, toolkit-single-native front_posix.c):
 * what a desktop entry or a file association names. Null run from a build.
 */
object Launcher {
    val path: String? get() = singleFile ?: System.getProperty("jpackage.app-path")

    /**
     * The single file this app was started by, where it was: named by its launcher (`TOOLKIT_SINGLE_FILE`), and only
     * where that names this very app (the jpackage launcher it unpacked is of the same name, or in the directory that file
     * unpacks, where the person gave the file another name), as a program the app starts inherits the variable.
     */
    val singleFile: String? = System.getenv("TOOLKIT_SINGLE_FILE")?.let { single ->
        val launcher = System.getProperty("jpackage.app-path")
        singleFileOf(single, launcher, System.getProperty("os.name").orEmpty())
            ?: single.takeIf { launcher != null && UnpackedPrograms.isOf(FilePath.of(launcher), FilePath.of(single)) }
    }

    /** [single], the file the launcher says started this process, where it names the app [launcher] is jpackage's launcher of, on [os]. */
    fun singleFileOf(single: String, launcher: String?, os: String): String? {
        launcher ?: return null
        return single.takeIf {
            when {
                os.startsWith("Windows") -> single.substringAfterLast('\\').equals(launcher.substringAfterLast('\\'), ignoreCase = true)
                // A file association or desktop entry names it, not the directory it unpacked, which a new version replaces.
                os.startsWith("Linux") -> single.substringAfterLast('/') == launcher.substringAfterLast('/')
                else -> false
            }
        }
    }
}

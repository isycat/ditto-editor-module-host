package toolkit.updates

import platform.Foundation.NSBundle
import toolkit.files.FilePath

/** The bundle the program is in, or its own file where it is in none, as a program for the terminal is. */
internal actual fun updatedProgram(): FilePath? {
    val file = NSBundle.mainBundle.executablePath?.let(FilePath::of) ?: return null
    // Contents/MacOS/<name> in the bundle.
    return file.parent?.parent?.parent?.takeIf { it.name.endsWith(".app") } ?: programOf(file)
}

internal actual val updateSystemName: String = "macos-arm64"

/** A bundle is a directory, which has one name. */
internal actual fun linkFile(file: FilePath, other: FilePath): Boolean = false

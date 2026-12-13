@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.AppKit.NSModalResponseOK
import platform.AppKit.NSOpenPanel
import platform.AppKit.NSSavePanel
import platform.Foundation.NSURL
import platform.UniformTypeIdentifiers.UTType
import toolkit.files.FilePath

/**
 * The system's own file dialogs on macOS, AppKit's open and save panels, as the JVM program's (nativefiledialog's, which
 * are these panels too). Each runs modally on the main thread, where the program's window is, from its queue
 * (Dispatchers.Main): never inside the event that asked for it, whose handling the modal loop would enter again.
 */
actual object SystemFileDialogs : FileDialogs {
    /** A file to open; the panel knows no project, so [within] is not kept to. */
    actual override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? = withContext(Dispatchers.Main) {
        val panel = NSOpenPanel.openPanel()
        panel.title = title
        panel.message = description
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        types(patterns)?.let { panel.allowedContentTypes = it }
        start?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        if (panel.runModal() == NSModalResponseOK) panel.URL?.path?.let(FilePath::of) else null
    }

    actual override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> = withContext(Dispatchers.Main) {
        val panel = NSOpenPanel.openPanel()
        panel.title = title
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = true
        start?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        if (panel.runModal() != NSModalResponseOK) emptyList()
        else panel.URLs.mapNotNull { (it as? NSURL)?.path?.let(FilePath::of) }
    }

    actual override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? = withContext(Dispatchers.Main) {
        val panel = NSSavePanel.savePanel()
        panel.title = title
        panel.message = description
        types(patterns)?.let { panel.allowedContentTypes = it }
        suggested.parent?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        panel.nameFieldStringValue = suggested.name
        if (panel.runModal() == NSModalResponseOK) panel.URL?.path?.let(FilePath::of) else null
    }

    actual override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? = withContext(Dispatchers.Main) {
        val panel = NSOpenPanel.openPanel()
        panel.title = title
        panel.canChooseFiles = false
        panel.canChooseDirectories = true
        panel.canCreateDirectories = true
        panel.allowsMultipleSelection = false
        start?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        if (panel.runModal() == NSModalResponseOK) panel.URL?.path?.let(FilePath::of) else null
    }

    /** The types of file [patterns] (`*.note`) allow, by their name extensions; null, any file, where one is `*`. */
    private fun types(patterns: List<String>): List<UTType>? {
        val extensions = patterns.map { it.removePrefix("*.") }
        if (extensions.any { it == "*" || it.isEmpty() }) return null
        return extensions.mapNotNull { UTType.typeWithFilenameExtension(it) }
    }
}

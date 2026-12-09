@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostDialogs
import platform.AppKit.NSModalResponseOK
import platform.AppKit.NSOpenPanel
import platform.AppKit.NSSavePanel
import platform.Foundation.NSURL
import platform.UniformTypeIdentifiers.UTType
import toolkit.files.FilePath

/**
 * The system's own file dialogs on macOS, AppKit's open and save panels, as the JVM host's (nativefiledialog's, which
 * are these panels too). Each runs modally on the main thread, where the program's window is.
 */
object MacDialogs : HostDialogs {
    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? {
        val panel = NSOpenPanel.openPanel()
        panel.title = title
        panel.message = description
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        types(patterns)?.let { panel.allowedContentTypes = it }
        directory?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        return if (panel.runModal() == NSModalResponseOK) panel.URL?.path?.let(FilePath::of) else null
    }

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? {
        val panel = NSSavePanel.savePanel()
        panel.title = title
        panel.message = description
        types(patterns)?.let { panel.allowedContentTypes = it }
        suggested.parent?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        panel.nameFieldStringValue = suggested.name
        return if (panel.runModal() == NSModalResponseOK) panel.URL?.path?.let(FilePath::of) else null
    }

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? {
        val panel = NSOpenPanel.openPanel()
        panel.title = title
        panel.canChooseFiles = false
        panel.canChooseDirectories = true
        panel.canCreateDirectories = true
        panel.allowsMultipleSelection = false
        directory?.let { panel.directoryURL = NSURL.fileURLWithPath(it.text, isDirectory = true) }
        return if (panel.runModal() == NSModalResponseOK) panel.URL?.path?.let(FilePath::of) else null
    }

    /** The types of file [patterns] (`*.note`) allow, by their name extensions; null, any file, where one is `*`. */
    private fun types(patterns: List<String>): List<UTType>? {
        val extensions = patterns.map { it.removePrefix("*.") }
        if (extensions.any { it == "*" || it.isEmpty() }) return null
        return extensions.mapNotNull { UTType.typeWithFilenameExtension(it) }
    }
}

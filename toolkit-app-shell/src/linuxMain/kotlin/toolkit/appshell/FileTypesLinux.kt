@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell

import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.programFile
import toolkit.files.programWindowClass
import toolkit.files.systemFiles
import toolkit.shell.FileOpener

internal actual fun platformLauncherFile(): FilePath? {
    val single = getenv("TOOLKIT_SINGLE_FILE")?.toKString()?.takeIf { it.isNotBlank() }
    if (single != null) return FilePath.of(single)
    val exe = programFile()?.text ?: return null
    if ("/build/bin/" in exe || "/build/classes/" in exe) return null
    return FilePath.of(exe)
}

internal actual fun platformFileTypesSystem(): FileTypesSystem? = LinuxNativeFileTypes()

/** Linux XDG shared-MIME and `.desktop` file-type registration for native programs (mirroring JVM `LinuxAssociations`). */
internal class LinuxNativeFileTypes(
    private val data: FilePath = linuxDataDir(),
    private val run: (List<String>) -> Pair<Int, String>? = ::runCommandOutput,
) : FileTypesSystem {

    private fun mimeFile(app: FileOpener) = data.resolve("mime/packages/${Product.id}-${app.id}.xml")
    private fun desktopEntry(app: FileOpener) = "${Product.id}-${app.id}.desktop"
    private fun desktopPath(app: FileOpener) = data.resolve("applications/${desktopEntry(app)}")
    private fun documentIconName(app: FileOpener) = "${Product.id}-${app.id}-document"
    private fun mimeIconPath(app: FileOpener) = data.resolve("icons/hicolor/256x256/mimetypes/${documentIconName(app)}.png")
    private fun iconName(app: FileOpener) = "${Product.id}-${app.id}"
    private fun iconPath(app: FileOpener, size: Int) = data.resolve("icons/hicolor/${size}x$size/apps/${iconName(app)}.png")
    private fun declared(app: FileOpener) = app.fileTypes.filter { it.declares }
    private fun mimeTypes(app: FileOpener) = app.fileTypes.map { it.mimeType }.distinct()

    private fun defaultFor(mimeType: String): String =
        run(listOf("xdg-mime", "query", "default", mimeType))?.takeIf { it.first == 0 }?.second?.trim().orEmpty()

    private fun exists(path: FilePath): Boolean = runBlocking { systemFiles.kind(path) == FileKind.FILE }
    private fun readText(path: FilePath): String? = runBlocking { runCatching { systemFiles.read(path).decodeToString() }.getOrNull() }
    private fun writeText(path: FilePath, text: String): Boolean {
        if (readText(path) == text) return false
        runBlocking { systemFiles.write(path, text.encodeToByteArray()) }
        return true
    }

    private fun documentIconSource(launcher: FilePath): FilePath? {
        val dir = launcher.parent ?: return null
        val name = launcher.name
        val names = listOf("$name-doc.png", "${name.lowercase()}-doc.png", "${Product.id}-doc.png", "document-icon.png").distinct()
        return names.asSequence().flatMap { file ->
            sequenceOf(dir.resolve(file), dir.parent?.resolve("lib/$file"))
        }.filterNotNull().firstOrNull(::exists)
    }

    private fun installedDocIcon(app: FileOpener, launcher: FilePath): String? =
        if (documentIconSource(launcher) != null && exists(mimeIconPath(app))) documentIconName(app) else null

    /** The app's icon and its size: `<program>.png` beside [launcher] or in its `lib`, or so by the running program, which a single file unpacks. */
    private fun icon(launcher: FilePath): Pair<ByteArray, Int>? {
        val file = sequenceOf(launcher, programFile()).filterNotNull().flatMap { program ->
            val name = program.name + ".png"
            sequenceOf(program.parent?.resolve(name), program.parent?.parent?.resolve("lib/$name"))
        }.filterNotNull().firstOrNull(::exists) ?: return null
        val bytes = runBlocking { runCatching { systemFiles.read(file) }.getOrNull() } ?: return null
        // A PNG's width: four bytes after its signature and its first chunk's length and name.
        if (bytes.size < 24 || bytes.decodeToString(1, 4) != "PNG") return null
        return bytes to (16..19).fold(0) { width, at -> (width shl 8) or (bytes[at].toInt() and 0xff) }
    }

    private fun installedIcon(app: FileOpener, launcher: FilePath): String? =
        icon(launcher)?.let { (_, size) -> iconName(app).takeIf { exists(iconPath(app, size)) } }

    override fun associated(app: FileOpener, launcher: FilePath): Boolean {
        val docIcon = installedDocIcon(app, launcher)
        val mimeOk = declared(app).isEmpty() || readText(mimeFile(app)) == mimeInfo(app, docIcon)
        val desktopOk = readText(desktopPath(app)) == desktopFile(app, launcher, installedIcon(app, launcher))
        val defaultsOk = !app.takesDefault || mimeTypes(app).all { defaultFor(it) == desktopEntry(app) }
        return mimeOk && desktopOk && defaultsOk
    }

    override fun associate(app: FileOpener, launcher: FilePath): List<String> {
        val said = ArrayList<String>()
        documentIconSource(launcher)?.let { src ->
            val target = mimeIconPath(app)
            val bytes = runBlocking { runCatching { systemFiles.read(src) }.getOrNull() }
            if (bytes != null) {
                val existing = runBlocking { runCatching { systemFiles.read(target) }.getOrNull() }
                if (existing == null || !existing.contentEquals(bytes)) {
                    runBlocking { systemFiles.write(target, bytes) }
                    said += "Wrote $target"
                    run(listOf("gtk-update-icon-cache", "-f", "-t", data.resolve("icons/hicolor").text))
                }
            }
        }
        val docIcon = installedDocIcon(app, launcher)
        val mime = mimeFile(app)
        if (declared(app).isNotEmpty() && writeText(mime, mimeInfo(app, docIcon))) {
            said += "Wrote $mime"
            run(listOf("update-mime-database", data.resolve("mime").text))
        }
        // Among the person's own icons, by name: a single-file app's picture lies in a directory a new version replaces.
        icon(launcher)?.let { (bytes, size) ->
            val target = iconPath(app, size)
            val existing = runBlocking { runCatching { systemFiles.read(target) }.getOrNull() }
            if (existing == null || !existing.contentEquals(bytes)) {
                runBlocking { systemFiles.write(target, bytes) }
                said += "Wrote $target"
            }
        }
        val entry = desktopEntry(app)
        val desktop = desktopPath(app)
        if (writeText(desktop, desktopFile(app, launcher, installedIcon(app, launcher)))) {
            said += "Wrote $desktop"
            run(listOf("update-desktop-database", data.resolve("applications").text))
        }
        if (app.takesDefault) {
            for (type in mimeTypes(app)) {
                if (defaultFor(type) == entry) continue
                if (run(listOf("xdg-mime", "default", entry, type))?.first == 0) {
                    said += "Made $entry the default for $type"
                }
            }
        }
        return said
    }

    private fun mimeInfo(app: FileOpener, docIcon: String?): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<mime-info xmlns=\"http://www.freedesktop.org/standards/shared-mime-info\">\n")
        for ((mimeType, types) in declared(app).groupBy { it.mimeType }) {
            append("  <mime-type type=\"").append(xml(mimeType)).append("\">\n")
            append("    <comment>").append(xml(types.first().description)).append("</comment>\n")
            if (docIcon != null) append("    <icon name=\"").append(xml(docIcon)).append("\"/>\n")
            for (type in types) append("    <glob pattern=\"*.").append(xml(type.extension)).append("\"/>\n")
            append("  </mime-type>\n")
        }
        append("</mime-info>\n")
    }

    private fun desktopFile(app: FileOpener, launcher: FilePath, icon: String?): String = buildString {
        append("[Desktop Entry]\n")
        append("Type=Application\n")
        append("Name=").append(app.name).append('\n')
        append("Exec=").append(exec(launcher.text)).append(" %f\n")
        if (icon != null) append("Icon=").append(icon).append('\n')
        append("MimeType=").append(mimeTypes(app).joinToString("") { "$it;" }).append('\n')
        append("Terminal=false\n")
        append("Categories=").append(app.categories.joinToString("") { "$it;" }).append('\n')
        // The class the app's windows carry, so the desktop shows them as this app. It then shows this entry's icon in place
        // of the windows' own, so an entry without one names no class.
        val windows = programWindowClass()
        if (icon != null && windows != null) append("StartupWMClass=").append(windows).append('\n')
    }

    companion object {
        private fun linuxDataDir(): FilePath {
            val xdg = getenv("XDG_DATA_HOME")?.toKString()?.takeIf { it.isNotBlank() }
            if (xdg != null) return FilePath.of(xdg)
            val home = getenv("HOME")?.toKString()?.takeIf { it.isNotBlank() } ?: "/"
            return FilePath.of(home).resolve(".local/share")
        }

        private fun exec(path: String) = "\"" + path.replace("\\", "\\\\\\\\").replace("\"", "\\\"").replace("`", "\\`").replace("$", "\\$") + "\""
        private fun xml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import platform.posix.readlink
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.systemFiles
import toolkit.shell.FileOpener

internal actual fun platformLauncherFile(): FilePath? {
    val single = getenv("TOOLKIT_SINGLE_FILE")?.toKString()?.takeIf { it.isNotBlank() }
    if (single != null) return FilePath.of(single)
    val exe = memScoped {
        val buffer = allocArray<ByteVar>(4096)
        val length = readlink("/proc/self/exe", buffer, 4095u)
        if (length <= 0) null else {
            buffer[length.toInt()] = 0
            buffer.toKString()
        }
    } ?: return null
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

    override fun associated(app: FileOpener, launcher: FilePath): Boolean {
        val docIcon = installedDocIcon(app, launcher)
        val mimeOk = declared(app).isEmpty() || readText(mimeFile(app)) == mimeInfo(app, docIcon)
        val desktopOk = readText(desktopPath(app)) == desktopFile(app, launcher)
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
        val entry = desktopEntry(app)
        val desktop = desktopPath(app)
        if (writeText(desktop, desktopFile(app, launcher))) {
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

    private fun desktopFile(app: FileOpener, launcher: FilePath): String = buildString {
        append("[Desktop Entry]\n")
        append("Type=Application\n")
        append("Name=").append(app.name).append('\n')
        append("Exec=").append(exec(launcher.text)).append(" %f\n")
        append("MimeType=").append(mimeTypes(app).joinToString("") { "$it;" }).append('\n')
        append("Terminal=false\n")
        append("Categories=").append(app.categories.joinToString("") { "$it;" }).append('\n')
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

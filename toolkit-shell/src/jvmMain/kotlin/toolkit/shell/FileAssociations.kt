package toolkit.shell

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.W32Errors
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinReg
import toolkit.files.FilePath
import toolkit.files.Install
import toolkit.files.Product
import toolkit.files.filePath
import toolkit.files.path
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Makes an exported app the opener of its own files ([FileOpener.fileTypes]) for the person using the computer, as it
 * starts, the way each system asks, with no prompt and no window: on Windows in the person's own classes in the registry
 * ([WindowsAssociations]), on Linux as a desktop entry and a shared MIME type in their own data directory, made the default
 * through xdg-mime ([LinuxAssociations]), and on macOS by registering the app's bundle, whose Info.plist declares its
 * types as the export wrote it, with LaunchServices ([MacAssociations]). Each looks first, and changes nothing that is so
 * already. A choice the person made in the system of another opener stays theirs: Windows keeps it apart, beyond any
 * program's reach, and Linux and macOS are asked only where they name none or one of the product's apps'.
 */
object FileAssociations {
    /**
     * Registers [app], started by [launcher], as the opener of its files on the system [os] names, keeping in [home] what
     * it needs to tell what it did before; what it changed, a line each, for the log.
     */
    fun ensure(app: FileOpener, launcher: Path, home: Path, os: String = System.getProperty("os.name")): List<String> {
        if (app.fileTypes.isEmpty()) return emptyList()
        return when {
            os.startsWith("Windows") -> WindowsAssociations(WindowsRegistry()).run {
                runCatching { leaveAppData() }
                ensure(app, launcher)
            }
            os.startsWith("Mac") -> MacAssociations(home.resolve(MacAssociations.STAMP), Commands).ensure(launcher)
            else -> LinuxAssociations(Associations.linuxData(), Commands).ensure(app, launcher)
        }
    }
}

/** A program the system offers, run with no window, its output read: how the associations ask the system. */
fun interface CommandRunner {
    /** Runs [command]; its exit code and what it printed, or null where there is no such program. */
    fun run(command: List<String>): CommandResult?
}

class CommandResult(val exit: Int, val output: String)

/** The system's own programs, each given half a minute. */
object Commands : CommandRunner {
    override fun run(command: List<String>): CommandResult? {
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (missing: java.io.IOException) {
            return null
        }
        process.outputStream.close()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return CommandResult(-1, output)
        }
        return CommandResult(process.exitValue(), output)
    }
}

/** One value in the registry: its [key] under the person's classes, its [name] (null for the key's default) and its [data]. */
data class RegistryValue(val key: String, val name: String?, val data: String)

/** The person's classes in the Windows registry (HKEY_CURRENT_USER\Software\Classes), read and written. */
interface Registry {
    /** The value [name] of [key] (its default where null), or null where it has none. */
    fun read(key: String, name: String? = null): String?

    /** Writes [values], all at once. */
    fun write(values: List<RegistryValue>)

    /**
     * The class the person chose in Windows to open files of [extension] (`.kt`), its UserChoice, which no program may
     * change and which outweighs the extension's own class; null where they chose none.
     */
    fun chosen(extension: String): String?
}

/**
 * Windows: each of the app's types as a class of its own, `<product>.<app>.<extension>`, named for what it is, drawn
 * with the launcher's icon and opened by the launcher with the file, and the extension naming it, under the person's
 * own classes, which need no administrator. A program that takes no default ([FileOpener.takesDefault]) is only listed
 * among the extension's openers (its OpenWithProgids), the extension's own class and content type left as they are. The
 * shell is told the associations changed once something was written.
 */
class WindowsAssociations(
    private val registry: Registry,
    private val thumbnailerDll: () -> Path? = ::installWindowsThumbnailerDll,
    private val changed: () -> Unit = ::shellAssociationsChanged,
) {
    constructor(registry: Registry, changed: () -> Unit) : this(registry, ::installWindowsThumbnailerDll, changed)

    /** The directory the program runs from, a single file's unpacked one among them, and where its document icon is kept ([CarriedDocumentIcon]). */
    internal var program: () -> FilePath? = { System.getProperty("jpackage.app-path")?.let(FilePath::of)?.parent }
    internal var iconPlace: () -> FilePath = { CarriedDocumentIcon.place() }

    private fun carriedIcon(launcher: Path): FilePath? =
        if (documentIconOf(launcher) != null) null else CarriedDocumentIcon.within(program(), launcher.fileName.toString().substringBeforeLast('.'))

    private fun iconOf(launcher: Path): Path =
        documentIconOf(launcher) ?: carriedIcon(launcher)?.let { CarriedDocumentIcon.kept(iconPlace()) }?.path ?: launcher

    /**
     * Gives the files [app] was made the opener of the icon the program carries, where they show the launcher's, and keeps the
     * copy they show as this version has it; asks nothing, as the person has said yes. Files of no such program stay as they are.
     */
    internal fun refreshIcon(app: FileOpener, launcher: Path) {
        val icon = carriedIcon(launcher) ?: return
        val place = iconPlace()
        fun value(type: FileType, shown: String) = RegistryValue("${progId(app, type)}\\DefaultIcon", null, "\"$shown\",0")
        fun shows(type: FileType, shown: String) = value(type, shown).let { holds(registry.read(it.key), it) }
        val old = app.fileTypes.filter { shows(it, launcher.toString()) }
        if (old.isEmpty() && app.fileTypes.none { shows(it, place.path.toString()) }) return
        val redrawn = CarriedDocumentIcon.keep(icon, place)
        if (CarriedDocumentIcon.kept(place) == null) return
        if (old.isNotEmpty()) registry.write(old.map { value(it, place.path.toString()) })
        if (redrawn || old.isNotEmpty()) changed()
    }

    /** What the registry holds for [app] started by [launcher]. */
    fun wanted(app: FileOpener, launcher: Path): List<RegistryValue> {
        val defaultIconValue = "\"${iconOf(launcher)}\",0"
        val entries = ArrayList<RegistryValue>()
        val thumbTypes = app.fileTypes.filter { it.thumbnail }
        val dll = if (thumbTypes.isNotEmpty()) registeredElsewhere() ?: thumbnailerDll() else null
        if (dll != null) {
            entries += RegistryValue("CLSID\\$THUMBNAIL_CLSID", null, "ditto Thumbnail Provider")
            entries += RegistryValue("CLSID\\$THUMBNAIL_CLSID", "DisableProcessIsolation", "dword:00000001")
            entries += RegistryValue("CLSID\\$THUMBNAIL_CLSID\\InprocServer32", null, dll.toString())
            entries += RegistryValue("CLSID\\$THUMBNAIL_CLSID\\InprocServer32", "ThreadingModel", "Apartment")
        }
        for (type in app.fileTypes) {
            val progId = progId(app, type)
            val extension = ".${type.extension}"
            if (app.takesDefault) {
                entries += RegistryValue(extension, null, progId)
                entries += RegistryValue(extension, "Content Type", type.mimeType)
            }
            entries += RegistryValue("$extension\\OpenWithProgids", progId, "")
            entries += RegistryValue(progId, null, type.description)
            entries += RegistryValue("$progId\\DefaultIcon", null, defaultIconValue)
            entries += RegistryValue("$progId\\shell\\open\\command", null, "\"$launcher\" \"%1\"")
            if (type.thumbnail && dll != null) {
                entries += RegistryValue("$progId\\ThumbnailCommand", null, "\"$launcher\" --thumbnail \"%1\" \"%2\" %3")
                entries += RegistryValue("$extension\\ShellEx\\$THUMBNAIL_SHELLEX", null, THUMBNAIL_CLSID)
            }
        }
        return entries
    }

    /** The thumbnailer another program registered from a directory of its own, where this one's is no newer; null where there is none. */
    private fun registeredElsewhere(): Path? {
        val registered = registry.read(WindowsThumbnailer.KEY) ?: return null
        val bytes = thumbnailerBytes() ?: return null
        val shared = WindowsThumbnailer.directory().resolve("shell/${WindowsThumbnailer.FILE}")
        return WindowsThumbnailer.standing(registered, bytes)?.takeIf { it != shared }?.path
    }

    /**
     * Moves what earlier hosts kept in the system's application data directory out of it, in the registry too
     * ([WindowsThumbnailer.leaveAppData]); the person's choice of opener stays as it is.
     */
    internal fun leaveAppData(
        local: Path? = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(Path::of),
        directory: FilePath = WindowsThumbnailer.directory(),
    ) {
        val moved = WindowsThumbnailer.leaveAppData(local?.filePath ?: return, registry.read(WindowsThumbnailer.KEY), thumbnailerBytes(), directory) {
            registry.write(listOf(RegistryValue(WindowsThumbnailer.KEY, null, it)))
        }
        if (moved) changed()
    }

    /**
     * Whether [launcher] opens all of [app]'s files already, as the registry means it rather than as its text reads: a
     * class's command and icon name the launcher, however the path is cased; the extension's own class counts only
     * where the person chose none in Windows, which outweighs it and which no program may change.
     */
    fun associated(app: FileOpener, launcher: Path): Boolean = needed(app, launcher).isEmpty()

    /** Of [wanted], those the registry does not hold in meaning yet, the extension's own class left out where the person chose one. */
    private fun needed(app: FileOpener, launcher: Path): List<RegistryValue> {
        val chosen = HashMap<String, String?>()
        return wanted(app, launcher).filter { value ->
            val ownClass = value.key.startsWith(".") && '\\' !in value.key
            if (ownClass && chosen.getOrPut(value.key) { registry.chosen(value.key) } != null) return@filter false
            !holds(registry.read(value.key, value.name), value)
        }
    }

    fun ensure(app: FileOpener, launcher: Path): List<String> {
        carriedIcon(launcher)?.let { CarriedDocumentIcon.keep(it, iconPlace()) }
        val missing = needed(app, launcher)
        if (missing.isEmpty()) return emptyList()
        registry.write(missing)
        changed()
        return missing.map { "Set HKCU\\Software\\Classes\\${it.key}${it.name?.let { name -> " $name" } ?: ""} to ${it.data}" }
    }

    companion object {
        /** COM CLSID of `toolkit-thumbnailer.dll` (`thumbnailer_win.c`). */
        const val THUMBNAIL_CLSID = WindowsThumbnailer.CLSID

        /** ShellEx IID for Windows `IThumbnailProvider`. */
        const val THUMBNAIL_SHELLEX = "{e357fccd-a995-4576-b01f-234630154e96}"

        private const val THUMBNAILER_RESOURCE = "/toolkit/single/native/windows-x86_64/${WindowsThumbnailer.FILE}"

        fun progId(app: FileOpener, type: FileType) = "${Product.id}.${app.id}.${type.extension}"

        /**
         * Document icon `.ico` placed beside [launcher] (`<stem>-doc.ico` or `document-icon.ico`), or null when none
         * ships beside the launcher.
         */
        fun documentIconOf(launcher: Path): Path? {
            val dir = launcher.parent ?: return null
            val stem = launcher.fileName?.toString()?.substringBeforeLast('.') ?: return null
            return CarriedDocumentIcon.names(stem).asSequence()
                .map { dir.resolve(it) }
                .firstOrNull { Files.isRegularFile(it) }
        }

        /**
         * Extracts `toolkit-thumbnailer.dll` from the classpath into the directory every program shares
         * ([WindowsThumbnailer.install]), so Explorer can load it per-user with no admin privileges. Returns null if not bundled.
         */
        fun installWindowsThumbnailerDll(): Path? = thumbnailerBytes()?.let { WindowsThumbnailer.install(it) }?.path

        /** The library as the host's jar carries it; null where it is not among the program's. */
        internal fun thumbnailerBytes(): ByteArray? =
            FileAssociations::class.java.getResourceAsStream(THUMBNAILER_RESOURCE)?.use { it.readBytes() }

        /**
         * Whether [now], as the registry holds it, means what [wanted] says: a command or an icon naming the same program
         * (Windows' paths are not case sensitive) with the same arguments, a content type in any case, other text as written.
         */
        internal fun holds(now: String?, wanted: RegistryValue): Boolean {
            if (now == null) return false
            return when {
                wanted.key.endsWith("\\shell\\open\\command", ignoreCase = true) ||
                    wanted.key.endsWith("\\DefaultIcon", ignoreCase = true) ||
                    wanted.key.endsWith("\\ThumbnailCommand", ignoreCase = true) -> {
                    val (program, rest) = split(now) ?: return false
                    val (wantedProgram, wantedRest) = split(wanted.data) ?: return false
                    samePath(program, wantedProgram) && rest == wantedRest
                }
                wanted.key.endsWith("\\InprocServer32", ignoreCase = true) && wanted.name == null ->
                    samePath(now.trim().trim('"'), wanted.data.trim().trim('"'))
                wanted.name == "Content Type" -> now.equals(wanted.data, ignoreCase = true)
                else -> now == wanted.data
            }
        }

        /** A command's or icon's program and what follows it: `"C:\a b\x.exe" "%1"` as `C:\a b\x.exe` and `"%1"`, `x.exe,0` as `x.exe` and `,0`. */
        private fun split(text: String): Pair<String, String>? {
            val value = text.trim()
            if (value.startsWith("\"")) {
                val close = value.indexOf('"', 1)
                if (close < 0) return null
                return value.substring(1, close) to value.substring(close + 1).trim()
            }
            val end = value.indexOfFirst { it == ' ' || it == ',' }.let { if (it < 0) value.length else it }
            return value.substring(0, end) to value.substring(end).trim()
        }

        /** Whether two Windows paths name one file: separators either way, `.` and `..` resolved, case ignored. */
        private fun samePath(a: String, b: String): Boolean {
            fun plain(path: String) = path.replace('/', '\\').split('\\').fold(ArrayList<String>()) { parts, part ->
                when (part) {
                    "", "." -> if (parts.isEmpty()) parts.add(part)
                    ".." -> if (parts.size > 1) parts.removeAt(parts.size - 1)
                    else -> parts.add(part)
                }
                parts
            }.joinToString("\\")
            return plain(a).equals(plain(b), ignoreCase = true)
        }

        /** Tells the shell the associations changed (SHChangeNotify, SHCNE_ASSOCCHANGED), so Explorer shows them at once. */
        fun shellAssociationsChanged() {
            toolkit.lwjgl.LwjglSetup.ensure()
            org.lwjgl.system.Library.loadNative(FileAssociations::class.java, "org.lwjgl", "shell32").use { shell ->
                org.lwjgl.system.JNI.invokePPV(SHCNE_ASSOCCHANGED, SHCNF_IDLIST, 0L, 0L, shell.getFunctionAddress("SHChangeNotify"))
            }
        }

        private const val SHCNE_ASSOCCHANGED = 0x08000000
        private const val SHCNF_IDLIST = 0
    }
}

/**
 * The person's classes in the Windows registry: read through the registry's own API (RegGetValue), which tells a value
 * that is not there from one that is, where `reg query` prints an unset default as text of its own in the system's
 * language; written with Windows' reg.exe, by `reg import` of a registry file, all values at once.
 */
class WindowsRegistry(
    private val run: CommandRunner = Commands,
    /** The key under HKEY_CURRENT_USER the classes are in: the person's classes, or a key of a test's own. */
    private val root: String = CLASSES,
) : Registry {
    private val reg = System.getenv("SystemRoot")?.let { Path.of(it, "System32", "reg.exe").toString() } ?: "reg.exe"

    override fun read(key: String, name: String?): String? = try {
        when (val raw = Advapi32Util.registryGetValue(WinReg.HKEY_CURRENT_USER, "$root\\$key", name ?: "")) {
            is String -> raw
            is Int -> "dword:%08x".format(raw)
            else -> null
        }
    } catch (e: Win32Exception) {
        if (e.errorCode == W32Errors.ERROR_FILE_NOT_FOUND) null else throw e
    }

    override fun chosen(extension: String): String? = try {
        Advapi32Util.registryGetValue(WinReg.HKEY_CURRENT_USER, "$FILE_EXTS\\$extension\\UserChoice", "ProgId") as? String
    } catch (e: Win32Exception) {
        if (e.errorCode == W32Errors.ERROR_FILE_NOT_FOUND) null else throw e
    }

    override fun write(values: List<RegistryValue>) {
        val file = Files.createTempFile(Install.temporary(), "associations", ".reg")
        try {
            // A registry file is UTF-16, little-endian, with its mark.
            Files.write(file, "\uFEFF${registryFile(values, root)}".toByteArray(StandardCharsets.UTF_16LE))
            val result = run.run(listOf(reg, "import", file.toString())) ?: error("Windows has no reg.exe")
            check(result.exit == 0) { "reg import failed (exit ${result.exit}): ${result.output.trim()}" }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    companion object {
        /** The person's own classes, under HKEY_CURRENT_USER. */
        const val CLASSES = "Software\\Classes"

        /** Where Explorer keeps each extension's UserChoice, under HKEY_CURRENT_USER. */
        const val FILE_EXTS = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts"

        /** [values] under [root] as a registry file Windows' reg.exe imports, each key once, in the order first named. */
        fun registryFile(values: List<RegistryValue>, root: String = CLASSES): String = buildString {
            append("Windows Registry Editor Version 5.00\r\n")
            for ((key, inKey) in values.groupBy { it.key }) {
                append("\r\n[HKEY_CURRENT_USER\\").append(root).append("\\").append(key).append("]\r\n")
                for (value in inKey) {
                    val rhs = if (value.data.startsWith("dword:")) value.data else quoted(value.data)
                    append(if (value.name == null) "@" else quoted(value.name)).append('=').append(rhs).append("\r\n")
                }
            }
        }

        private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}

/**
 * Linux: the app's types in the person's shared MIME database (`mime/packages/<product>-<app>.xml`, compiled by
 * update-mime-database), a desktop entry for the app opening them (`applications/<product>-<app>.desktop`), and each type's
 * default opener set to it through xdg-mime where it is not already, all under the person's own data directory [data]. Only
 * the types the app declares ([FileType.declares]) go in the database; a program that takes no default
 * ([FileOpener.takesDefault]) is only offered for its types, by its desktop entry, and xdg-mime is never asked.
 */
class LinuxAssociations(
    private val data: Path,
    private val run: CommandRunner,
    private val thumbnailerHelper: () -> Path? = { installLinuxThumbnailer(data) },
) {
    constructor(data: Path, run: CommandRunner) : this(data, run, { installLinuxThumbnailer(data) })
    private fun mimeFile(app: FileOpener) = data.resolve("mime").resolve("packages").resolve("${Product.id}-${app.id}.xml")
    private fun desktopPath(app: FileOpener) = data.resolve("applications").resolve(desktopEntry(app))
    private fun thumbnailerPath(app: FileOpener) = data.resolve("thumbnailers").resolve(thumbnailerEntry(app))

    /** The opener xdg-mime names for [mimeType], or the empty text for none. */
    private fun defaultFor(mimeType: String) =
        run.run(listOf("xdg-mime", "query", "default", mimeType))?.takeIf { it.exit == 0 }?.output?.trim().orEmpty()

    /** Where the app's icon goes among the person's icons, as the icon theme's fallback (hicolor) keeps one [size] pixels square. */
    private fun iconPath(app: FileOpener, size: Int) = data.resolve("icons/hicolor/${size}x$size/apps").resolve("${iconName(app)}.png")

    /** Where the app's document icon goes among the person's MIME icons in the hicolor theme. */
    private fun mimeIconPath(app: FileOpener, size: Int) = data.resolve("icons/hicolor/${size}x$size/mimetypes").resolve("${documentIconName(app)}.png")

    /** The app's icon as installed, by the name its desktop entry gives it; null where none is. */
    private fun installedIcon(app: FileOpener, launcher: Path): String? {
        val picture = iconOf(launcher) ?: return null
        val size = runCatching { javax.imageio.ImageIO.read(picture.toFile())?.width }.getOrNull() ?: return null
        return iconName(app).takeIf { iconPath(app, size).exists() }
    }

    /** The app's document icon name when installed in the hicolor theme; null when none ships beside [launcher]. */
    private fun installedDocIcon(app: FileOpener, launcher: Path): String? {
        if (documentIconOf(launcher) == null) return null
        return documentIconName(app).takeIf { mimeIconPath(app, 64).exists() }
    }

    /** Whether [app] started by [launcher] is the opener of all its types already: its files as written, and the default of each. */
    fun associated(app: FileOpener, launcher: Path): Boolean {
        val docIcon = installedDocIcon(app, launcher)
        val thumbOk = !app.hasThumbnails || holds(thumbnailerPath(app), thumbnailerFile(app, launcher, thumbnailerHelper()))
        return (declared(app).isEmpty() || holds(mimeFile(app), mimeInfo(app, docIcon))) &&
            holds(desktopPath(app), desktopFile(app, launcher, installedIcon(app, launcher))) &&
            thumbOk &&
            (!app.takesDefault || mimeTypes(app).all { defaultFor(it) == desktopEntry(app) })
    }

    /**
     * Makes [app] started by [launcher] the opener of its types; what it changed, a line each. The person's own choice of
     * another program as a type's default stays, unless [take], as when they asked for this one.
     */
    fun ensure(app: FileOpener, launcher: Path, take: Boolean = false): List<String> {
        val said = ArrayList<String>()
        var docIconsChanged = false
        // Install folded-page document MIME icons across hicolor sizes when `<name>-doc.png` ships beside the launcher.
        documentIconOf(launcher)?.let { docPng ->
            val src = runCatching { javax.imageio.ImageIO.read(docPng.toFile()) }.getOrNull()
            if (src != null) {
                for (size in DocumentIcons.LINUX_SIZES) {
                    val scaled = AppIcons.scaled(src, size)
                    val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(scaled, "png", it) }.toByteArray()
                    val installed = mimeIconPath(app, size)
                    if (!installed.exists() || !Files.readAllBytes(installed).contentEquals(bytes)) {
                        Files.createDirectories(installed.parent)
                        Files.write(installed, bytes)
                        said += "Wrote $installed"
                        docIconsChanged = true
                    }
                }
            }
        }
        val docIcon = installedDocIcon(app, launcher)
        val mime = mimeFile(app)
        if (declared(app).isNotEmpty() && write(mime, mimeInfo(app, docIcon))) {
            said += "Wrote $mime"
            run.run(listOf("update-mime-database", data.resolve("mime").toString()))
        }
        // The icon among the person's own, by name: a single-file app's picture lies in a directory a new version replaces.
        iconOf(launcher)?.let { picture ->
            val bytes = Files.readAllBytes(picture)
            val size = runCatching { javax.imageio.ImageIO.read(picture.toFile())?.width }.getOrNull()
            if (size != null) {
                val installed = iconPath(app, size)
                if (!installed.exists() || !Files.readAllBytes(installed).contentEquals(bytes)) {
                    Files.createDirectories(installed.parent)
                    Files.write(installed, bytes)
                    said += "Wrote $installed"
                }
            }
        }
        if (docIconsChanged) {
            run.run(listOf("gtk-update-icon-cache", "-f", "-t", data.resolve("icons/hicolor").toString()))
        }
        if (app.hasThumbnails) {
            val helper = thumbnailerHelper()
            val thumb = thumbnailerPath(app)
            if (write(thumb, thumbnailerFile(app, launcher, helper))) {
                said += "Wrote $thumb"
            }
        }
        val entry = desktopEntry(app)
        val desktop = desktopPath(app)
        if (write(desktop, desktopFile(app, launcher, installedIcon(app, launcher)))) {
            said += "Wrote $desktop"
            run.run(listOf("update-desktop-database", data.resolve("applications").toString()))
        }
        if (app.takesDefault) for (type in mimeTypes(app)) {
            val current = defaultFor(type)
            // The person's own choice of another program stays, unless they asked for this one: only none, or one of the product's apps', is taken.
            if (current == entry || (!take && current.isNotEmpty() && !current.startsWith("${Product.id}-"))) continue
            if (run.run(listOf("xdg-mime", "default", entry, type))?.exit == 0) said += "Made $entry the default for $type"
        }
        return said
    }

    private fun holds(file: Path, text: String) = file.exists() && file.readText() == text

    /** Writes [text] to [file] unless it holds it already; whether it wrote. */
    private fun write(file: Path, text: String): Boolean {
        if (holds(file, text)) return false
        Files.createDirectories(file.parent)
        file.writeText(text)
        return true
    }

    companion object {
        fun desktopEntry(app: FileOpener) = "${Product.id}-${app.id}.desktop"

        fun thumbnailerEntry(app: FileOpener) = "${Product.id}-${app.id}.thumbnailer"

        /** The app's MIME types, each once, though several of its types share one. */
        private fun mimeTypes(app: FileOpener) = app.fileTypes.map { it.mimeType }.distinct()

        /** The app's MIME types that request generated preview thumbnails. */
        private fun thumbnailMimeTypes(app: FileOpener) = app.fileTypes.filter { it.thumbnail }.map { it.mimeType }.distinct()

        /** The types the app names to the system itself ([FileType.declares]). */
        private fun declared(app: FileOpener) = app.fileTypes.filter { it.declares }

        /** The app's own types for the shared MIME database: each its type, what it is, optional [docIcon], and its files' patterns. */
        fun mimeInfo(app: FileOpener, docIcon: String? = null): String = buildString {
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

        /** The freedesktop `.thumbnailer` entry for [app]'s thumbnail-enabled MIME types. */
        fun thumbnailerFile(app: FileOpener, launcher: Path, helper: Path? = null): String = buildString {
            append("[Thumbnailer Entry]\n")
            if (helper != null) {
                append("TryExec=").append(helper.toString()).append('\n')
                append("Exec=").append(exec(helper.toString())).append(' ').append(exec(launcher.toString())).append(" %i %o %s\n")
            } else {
                append("TryExec=").append(launcher.toString()).append('\n')
                append("Exec=").append(exec(launcher.toString())).append(" --thumbnail %i %o %s\n")
            }
            append("MimeType=").append(thumbnailMimeTypes(app).joinToString("") { "$it;" }).append('\n')
        }

        /** The name the app's icon goes by among the person's icons. */
        fun iconName(app: FileOpener) = "${Product.id}-${app.id}"

        /** The hicolor MIME icon name for [app]'s folded-page document icon. */
        fun documentIconName(app: FileOpener) = "${Product.id}-${app.id}-document"

        /**
         * The picture the app's launcher shows: jpackage keeps a Linux launcher's beside its directory, `lib/<launcher>.png`,
         * for [launcher] where it is jpackage's or the toolkit's front, or for the jpackage launcher running this app where
         * [launcher] is the single file it was unpacked from. Null where there is none.
         */
        fun iconOf(launcher: Path): Path? =
            sequenceOf(launcher, System.getProperty("jpackage.app-path")?.let { Path.of(it) })
                .filterNotNull()
                .mapNotNull { it.parent?.parent?.resolve("lib")?.resolve("${it.fileName}.png") }
                .firstOrNull { it.exists() }

        /**
         * The folded-page document icon PNG shipped beside [launcher] (`<name>-doc.png` or `lib/<name>-doc.png`),
         * or null when none ships beside the launcher.
         */
        fun documentIconOf(launcher: Path): Path? =
            sequenceOf(launcher, System.getProperty("jpackage.app-path")?.let { Path.of(it) })
                .filterNotNull()
                .flatMap { path ->
                    val name = path.fileName?.toString()
                    if (name == null) emptySequence()
                    else {
                        val names = listOf("$name-doc.png", "${name.lowercase()}-doc.png", "${Product.id}-doc.png", "document-icon.png").distinct()
                        names.asSequence().flatMap { file ->
                            sequenceOf(
                                path.parent?.resolve(file),
                                path.parent?.parent?.resolve("lib")?.resolve(file),
                            )
                        }
                    }
                }
                .filterNotNull()
                .firstOrNull { it.exists() }

        /** Extracts the bundled Linux `toolkit-thumbnailer` helper into `<data>/ditto/toolkit-thumbnailer`, or null if absent. */
        fun installLinuxThumbnailer(data: Path): Path? {
            val arch = when (val a = System.getProperty("os.arch").orEmpty().lowercase()) {
                "aarch64", "arm64" -> "aarch64"
                else -> "x86_64"
            }
            val resource = "/toolkit/single/native/linux-$arch/toolkit-thumbnailer"
            val bytes = FileAssociations::class.java.getResourceAsStream(resource)?.use { it.readBytes() } ?: return null
            val target = data.resolve("ditto").resolve("toolkit-thumbnailer")
            if (!target.exists() || !runCatching { Files.readAllBytes(target).contentEquals(bytes) }.getOrDefault(false)) {
                Files.createDirectories(target.parent)
                Files.write(target, bytes)
                target.toFile().setExecutable(true)
            }
            return target
        }

        /** The app's desktop entry: its name, its launcher given the file opened, its [icon] by name, and its types. */
        fun desktopFile(app: FileOpener, launcher: Path, icon: String? = null): String {
            return buildString {
                append("[Desktop Entry]\n")
                append("Type=Application\n")
                append("Name=").append(app.name).append('\n')
                append("Exec=").append(exec(launcher.toString())).append(" %f\n")
                if (icon != null) append("Icon=").append(icon).append('\n')
                append("MimeType=").append(mimeTypes(app).joinToString("") { "$it;" }).append('\n')
                append("Terminal=false\n")
                append("Categories=").append(app.categories.joinToString("") { "$it;" }).append('\n')
                // The class the app's windows carry (toolkit.ui.host.TaskbarEntry), so the desktop shows them as this app.
                append("StartupWMClass=").append(toolkit.shell.AppUserModel.forLauncher(launcher.toString())).append('\n')
            }
        }

        /** [path] as a desktop entry's Exec quotes an argument: in double quotes, with ", `, $ and \ escaped. */
        private fun exec(path: String) = "\"" + path.replace("\\", "\\\\\\\\").replace("\"", "\\\"").replace("`", "\\`").replace("$", "\\$") + "\""

        private fun xml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}

/**
 * macOS: the app's bundle registered with LaunchServices (`lsregister -f`), whose Info.plist declares the app's types as
 * its own (the export writes them), so LaunchServices takes it as their opener; done again only once the bundle moved
 * or changed, as [stamp] remembers.
 */
class MacAssociations(private val stamp: Path, private val run: CommandRunner) {
    fun ensure(launcher: Path): List<String> {
        // A launcher at <app>.app/Contents/MacOS/<name>.
        val bundle = launcher.parent?.parent?.parent?.takeIf { it.fileName.toString().endsWith(".app") && it.isDirectory() } ?: return emptyList()
        val plist = bundle.resolve("Contents").resolve("Info.plist")
        val now = "$bundle\n" + if (plist.exists()) sha256(Files.readAllBytes(plist)) else ""
        if (stamp.exists() && stamp.readText() == now) return emptyList()
        val result = run.run(listOf(LSREGISTER, "-f", bundle.toString())) ?: return emptyList()
        if (result.exit != 0) return listOf("lsregister failed (exit ${result.exit}): ${result.output.trim()}")
        val said = ArrayList<String>()
        said += "Registered $bundle with LaunchServices"
        val plugins = bundle.resolve("Contents").resolve("PlugIns")
        if (plugins.isDirectory()) {
            Files.list(plugins).use { stream ->
                stream.filter { it.fileName.toString().endsWith(".appex") && it.isDirectory() }.forEach { appex ->
                    val plug = run.run(listOf(PLUGINKIT, "-a", appex.toString()))
                    if (plug != null && plug.exit == 0) said += "Registered Quick Look extension $appex"
                }
            }
        }
        Files.createDirectories(stamp.parent)
        stamp.writeText(now)
        return said
    }

    companion object {
        const val STAMP = "launch-services-stamp"
        const val LSREGISTER = "/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister"
        const val PLUGINKIT = "/usr/bin/pluginkit"

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** How a system makes a program the opener of its files, and tells whether it is already. */
interface Associations {
    /** Whether [app] started by [launcher] opens all its files already. */
    fun associated(app: FileOpener, launcher: Path): Boolean

    /** Makes [app] started by [launcher] the opener of its files, as the person asked; what it changed, a line each. */
    fun associate(app: FileOpener, launcher: Path): List<String>

    /** Puts right what an earlier version of the host left on the computer, asking nothing: called as a program starts, before [associated]. */
    fun tidy() {}

    /** [tidy], where the program is [app] started by [launcher], whose files it may put right too. */
    fun tidy(app: FileOpener, launcher: Path) = tidy()

    companion object {
        /**
         * The system's, as [os] names it: the person's classes in the registry on Windows, their own MIME database and
         * xdg-mime on Linux; null on macOS, where a bundle's Info.plist declares its files and the system asks no program.
         */
        fun of(os: String = System.getProperty("os.name"), linuxData: () -> Path = ::linuxData): Associations? = when {
            os.startsWith("Windows") -> WindowsAssociations(WindowsRegistry()).let { windows ->
                object : Associations {
                    override fun associated(app: FileOpener, launcher: Path) = windows.associated(app, launcher)
                    override fun associate(app: FileOpener, launcher: Path) = windows.ensure(app, launcher)
                    override fun tidy() = windows.leaveAppData()
                    override fun tidy(app: FileOpener, launcher: Path) {
                        tidy()
                        windows.refreshIcon(app, launcher)
                    }
                }
            }
            os.startsWith("Mac") -> null
            else -> LinuxAssociations(linuxData(), Commands).let { linux ->
                object : Associations {
                    override fun associated(app: FileOpener, launcher: Path) = linux.associated(app, launcher)
                    override fun associate(app: FileOpener, launcher: Path) = linux.ensure(app, launcher, take = true)
                }
            }
        }

        /** Where Linux keeps the person's own applications and MIME types: XDG_DATA_HOME, or ~/.local/share. */
        fun linuxData(): Path = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".local", "share")
    }
}

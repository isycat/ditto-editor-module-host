@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell

import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.posix._wgetenv
import platform.windows.DWORDVar
import platform.windows.ERROR_FILE_NOT_FOUND
import platform.windows.ERROR_SUCCESS
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.GetFileAttributesW
import platform.windows.GetModuleFileNameW
import platform.windows.HKEYVar
import platform.windows.HKEY_CURRENT_USER
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.KEY_SET_VALUE
import platform.windows.REG_OPTION_NON_VOLATILE
import platform.windows.REG_SZ
import platform.windows.RRF_RT_REG_SZ
import platform.windows.RegCloseKey
import platform.windows.RegCreateKeyExW
import platform.windows.RegGetValueW
import platform.windows.RegSetValueExW
import platform.windows.SHChangeNotify
import platform.windows.WCHARVar
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.programDirectory
import toolkit.shell.CarriedDocumentIcon
import toolkit.shell.FileOpener
import toolkit.shell.FileType
import toolkit.shell.WindowsThumbnailer

internal actual fun platformLauncherFile(): FilePath? {
    val single = memScoped { _wgetenv("TOOLKIT_SINGLE_FILE".wcstr.ptr)?.toKString() }?.takeIf { it.isNotBlank() }
    if (single != null) return FilePath.of(single)
    val exe = memScoped {
        val buffer = allocArray<WCHARVar>(32768)
        val length = GetModuleFileNameW(null, buffer, 32768u)
        if (length == 0u || length >= 32768u) null else buffer.toKString()
    } ?: return null
    val normalized = exe.replace('\\', '/').lowercase()
    if ("/build/bin/" in normalized || "/build/classes/" in normalized) return null
    val tempDirs = listOfNotNull(
        memScoped { _wgetenv("TEMP".wcstr.ptr)?.toKString() },
        memScoped { _wgetenv("TMP".wcstr.ptr)?.toKString() },
    ).filter { it.isNotBlank() }.map { it.replace('\\', '/').trimEnd('/').lowercase() + "/" }
    if (tempDirs.any { normalized.startsWith(it) }) return null
    return FilePath.of(exe)
}

internal actual fun platformFileTypesSystem(): FileTypesSystem? = WindowsNativeFileTypes()

/** One Windows HKCU\Software\Classes value to read or write. */
internal data class NativeRegistryEntry(val key: String, val name: String?, val data: String)

/** Windows HKCU file-type registration (mirroring JVM `WindowsAssociations`) with no admin rights required. */
internal class WindowsNativeFileTypes(
    private val root: String = CLASSES,
    private val readValue: (key: String, name: String?) -> String? = { k, n -> regReadString("$root\\$k", n) },
    private val readChosen: (ext: String) -> String? = { ext -> regReadString("$FILE_EXTS\\$ext\\UserChoice", "ProgId") },
    private val writeValues: (List<NativeRegistryEntry>) -> Unit = { entries -> entries.forEach { regWriteString("$root\\${it.key}", it.name, it.data) } },
    private val notifyShell: () -> Unit = { SHChangeNotify(SHCNE_ASSOCCHANGED, SHCNF_IDLIST, null, null) },
    private val isFile: (String) -> Boolean = ::isRegularFileWindows,
    private val program: () -> FilePath? = ::programDirectory,
    private val iconPlace: () -> FilePath = { CarriedDocumentIcon.place() },
) : FileTypesSystem {

    override fun associated(app: FileOpener, launcher: FilePath): Boolean =
        needed(app, launcher).isEmpty() && chosenOtherwise(app).isEmpty()

    override fun associate(app: FileOpener, launcher: FilePath): List<String> {
        carriedIcon(windowsText(launcher))?.let { CarriedDocumentIcon.keep(it, iconPlace()) }
        val missing = needed(app, launcher)
        if (missing.isNotEmpty()) {
            writeValues(missing)
            notifyShell()
        }
        val others = chosenOtherwise(app)
        if (others.isNotEmpty()) {
            val named = others.joinToString(", ") { ".$it" }
            throw IllegalStateException(
                "Windows keeps your own choice of app for $named. Right-click such a file, Open with, Choose another app, pick ${app.name} and tick Always",
            )
        }
        return missing.map { "Set HKCU\\$root\\${it.key}${it.name?.let { n -> " $n" } ?: ""} to ${it.data}" }
    }

    /**
     * Moves what earlier hosts kept in the system's application data directory out of it, in the registry too
     * ([WindowsThumbnailer.leaveAppData]), with the thumbnailer where the program has it beside it.
     */
    override fun tidy() {
        val local = memScoped { _wgetenv("LOCALAPPDATA".wcstr.ptr)?.toKString() }?.takeIf { it.isNotBlank() } ?: return
        val dll = programDirectory()?.let { runCatching { Disk.read(it.resolve(WindowsThumbnailer.FILE)) }.getOrNull() }
        val moved = WindowsThumbnailer.leaveAppData(FilePath.of(local), readValue(WindowsThumbnailer.KEY, null), dll) {
            writeValues(listOf(NativeRegistryEntry(WindowsThumbnailer.KEY, null, it)))
        }
        if (moved) notifyShell()
    }

    override fun tidy(app: FileOpener, launcher: FilePath) {
        tidy()
        refreshIcon(app, windowsText(launcher))
    }

    /**
     * Gives the files [app] was made the opener of the icon the program carries, where they show the launcher's, and keeps the
     * copy they show as this version has it; asks nothing, as the person has said yes. Files of no such program stay as they are.
     */
    private fun refreshIcon(app: FileOpener, launcher: String) {
        val icon = carriedIcon(launcher) ?: return
        val place = iconPlace()
        fun value(type: FileType, shown: String) = NativeRegistryEntry("${progId(app, type)}\\DefaultIcon", null, "\"$shown\",0")
        fun shows(type: FileType, shown: String) = value(type, shown).let { holds(readValue(it.key, it.name), it) }
        val old = app.fileTypes.filter { shows(it, launcher) }
        if (old.isEmpty() && app.fileTypes.none { shows(it, windowsText(place)) }) return
        val redrawn = CarriedDocumentIcon.keep(icon, place)
        if (CarriedDocumentIcon.kept(place) == null) return
        if (old.isNotEmpty()) writeValues(old.map { value(it, windowsText(place)) })
        if (redrawn || old.isNotEmpty()) notifyShell()
    }

    private fun carriedIcon(launcher: String): FilePath? =
        if (documentIconOf(launcher) != null) null else CarriedDocumentIcon.within(program(), launcher.substringAfterLast('\\').substringBeforeLast('.'))

    private fun windowsText(path: FilePath) = WindowsThumbnailer.windowsText(path)

    /** Extensions for a default-taking opener where Windows UserChoice currently points to another app's ProgId. */
    private fun chosenOtherwise(app: FileOpener): List<String> {
        if (!app.takesDefault) return emptyList()
        return app.fileTypes.filter { type ->
            val chosen = readChosen(".${type.extension}")
            chosen != null && !chosen.equals(progId(app, type), ignoreCase = true)
        }.map { it.extension }
    }

    internal fun wanted(app: FileOpener, launcher: FilePath): List<NativeRegistryEntry> {
        val winLauncher = windowsText(launcher)
        val docIcon = documentIconOf(winLauncher) ?: carriedIcon(winLauncher)?.let { CarriedDocumentIcon.kept(iconPlace()) }?.let(::windowsText)
        val defaultIconValue = "\"${docIcon ?: winLauncher}\",0"
        val entries = ArrayList<NativeRegistryEntry>()
        for (type in app.fileTypes) {
            val progId = progId(app, type)
            val extension = ".${type.extension}"
            if (app.takesDefault) {
                entries += NativeRegistryEntry(extension, null, progId)
                entries += NativeRegistryEntry(extension, "Content Type", type.mimeType)
            }
            entries += NativeRegistryEntry("$extension\\OpenWithProgids", progId, "")
            entries += NativeRegistryEntry(progId, null, type.description)
            entries += NativeRegistryEntry("$progId\\DefaultIcon", null, defaultIconValue)
            entries += NativeRegistryEntry("$progId\\shell\\open\\command", null, "\"$winLauncher\" \"%1\"")
        }
        return entries
    }

    private fun needed(app: FileOpener, launcher: FilePath): List<NativeRegistryEntry> {
        val chosen = HashMap<String, String?>()
        return wanted(app, launcher).filter { entry ->
            val ownClass = entry.key.startsWith(".") && '\\' !in entry.key
            if (ownClass && chosen.getOrPut(entry.key) { readChosen(entry.key) } != null) return@filter false
            !holds(readValue(entry.key, entry.name), entry)
        }
    }

    private fun documentIconOf(winLauncher: String): String? {
        val sep = winLauncher.lastIndexOf('\\')
        if (sep < 0) return null
        val dir = winLauncher.substring(0, sep)
        val fileName = winLauncher.substring(sep + 1)
        val stem = fileName.substringBeforeLast('.')
        return CarriedDocumentIcon.names(stem).map { "$dir\\$it" }.firstOrNull(isFile)
    }

    companion object {
        const val CLASSES = "Software\\Classes"
        const val FILE_EXTS = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts"
        private const val SHCNE_ASSOCCHANGED = 0x08000000
        private const val SHCNF_IDLIST: UInt = 0u

        fun progId(app: FileOpener, type: FileType) = "${Product.id}.${app.id}.${type.extension}"

        internal fun holds(now: String?, wanted: NativeRegistryEntry): Boolean {
            if (now == null) return false
            return when {
                wanted.key.endsWith("\\shell\\open\\command", ignoreCase = true) ||
                    wanted.key.endsWith("\\DefaultIcon", ignoreCase = true) -> {
                    val (program, rest) = split(now) ?: return false
                    val (wantedProgram, wantedRest) = split(wanted.data) ?: return false
                    samePath(program, wantedProgram) && rest == wantedRest
                }
                wanted.name == "Content Type" -> now.equals(wanted.data, ignoreCase = true)
                else -> now == wanted.data
            }
        }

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
    }
}

private fun isRegularFileWindows(path: String): Boolean {
    val attrs = GetFileAttributesW(path)
    return attrs != INVALID_FILE_ATTRIBUTES && (attrs and FILE_ATTRIBUTE_DIRECTORY.convert()) == 0u
}

private fun regReadString(subKey: String, valueName: String?): String? = memScoped {
    val size = alloc<DWORDVar>()
    val first = RegGetValueW(HKEY_CURRENT_USER, subKey, valueName ?: "", RRF_RT_REG_SZ.convert(), null, null, size.ptr)
    if (first == ERROR_FILE_NOT_FOUND || first != ERROR_SUCCESS) return null
    val chars = (size.value.toInt() / 2).coerceAtLeast(1)
    val buffer = allocArray<WCHARVar>(chars + 1)
    val second = RegGetValueW(HKEY_CURRENT_USER, subKey, valueName ?: "", RRF_RT_REG_SZ.convert(), null, buffer, size.ptr)
    if (second != ERROR_SUCCESS) return null
    buffer.toKString()
}

private fun regWriteString(subKey: String, valueName: String?, value: String) = memScoped {
    val key = alloc<HKEYVar>()
    val created = RegCreateKeyExW(
        HKEY_CURRENT_USER,
        subKey,
        0u,
        null,
        REG_OPTION_NON_VOLATILE.convert(),
        KEY_SET_VALUE.convert(),
        null,
        key.ptr,
        null,
    )
    check(created == ERROR_SUCCESS) { "RegCreateKeyExW failed for HKCU\\$subKey (error $created)" }
    try {
        val wide = allocArray<UShortVar>(value.length + 1)
        for (i in value.indices) wide[i] = value[i].code.toUShort()
        wide[value.length] = 0u
        val byteLen = ((value.length + 1) * 2).convert<UInt>()
        val wrote = RegSetValueExW(key.value, valueName ?: "", 0u, REG_SZ.convert(), wide.reinterpret(), byteLen)
        check(wrote == ERROR_SUCCESS) { "RegSetValueExW failed for HKCU\\$subKey ${valueName ?: "@"} (error $wrote)" }
    } finally {
        RegCloseKey(key.value)
    }
}

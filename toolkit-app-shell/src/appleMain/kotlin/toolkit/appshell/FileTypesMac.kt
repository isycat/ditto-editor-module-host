package toolkit.appshell

import kotlinx.coroutines.runBlocking
import platform.Foundation.NSBundle
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.Sha256
import toolkit.files.systemFiles
import toolkit.shell.FileOpener

internal actual fun platformLauncherFile(): FilePath? {
    val exe = NSBundle.mainBundle.executablePath ?: return null
    if ("/build/bin/" in exe || "/build/classes/" in exe) return null
    val path = FilePath.of(exe)
    val bundle = bundleOf(path) ?: return null
    return path.takeIf { bundle.name.endsWith(".app") }
}

internal actual fun platformFileTypesSystem(): FileTypesSystem? = MacNativeFileTypes()

/** macOS LaunchServices bundle registration for native `.app` bundles (mirroring JVM `MacAssociations`). */
internal class MacNativeFileTypes(
    private val run: (List<String>) -> Pair<Int, String>? = ::runCommandOutput,
) : FileTypesSystem {

    private fun stampPath(app: FileOpener): FilePath = Product.home().resolve("${app.id}-launch-services-stamp")

    private fun stampValue(bundle: FilePath): String {
        val plist = bundle.resolve("Contents/Info.plist")
        val hash = runBlocking {
            runCatching {
                if (systemFiles.kind(plist) == FileKind.FILE) Sha256.hex(systemFiles.read(plist)) else ""
            }.getOrDefault("")
        }
        return "${bundle.text}\n$hash"
    }

    override fun associated(app: FileOpener, launcher: FilePath): Boolean {
        val bundle = bundleOf(launcher) ?: return true
        val stamp = stampPath(app)
        val current = runBlocking { runCatching { systemFiles.read(stamp).decodeToString() }.getOrNull() }
        return current == stampValue(bundle)
    }

    override fun associate(app: FileOpener, launcher: FilePath): List<String> {
        val bundle = bundleOf(launcher) ?: return emptyList()
        val now = stampValue(bundle)
        val result = run(listOf(LSREGISTER, "-f", bundle.text)) ?: return emptyList()
        check(result.first == 0) { "lsregister failed (exit ${result.first}): ${result.second.trim()}" }
        val said = ArrayList<String>()
        said += "Registered ${bundle.text} with LaunchServices"
        runBlocking { systemFiles.write(stampPath(app), now.encodeToByteArray()) }
        return said
    }

    companion object {
        const val LSREGISTER = "/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister"
    }
}

private fun bundleOf(launcher: FilePath): FilePath? =
    launcher.parent?.parent?.parent?.takeIf { it.name.endsWith(".app") }

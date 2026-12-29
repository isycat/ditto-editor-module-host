package toolkit.appshell.update

import toolkit.files.FilePath
import toolkit.files.path
import toolkit.shell.Launcher
import toolkit.shell.Outside
import toolkit.shell.PersonsEnvironment
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.time.LocalDate
import kotlin.system.exitProcess

private val os = System.getProperty("os.name").orEmpty()

internal actual fun updatedProgram(): FilePath? {
    if (!os.startsWith("Mac")) return Launcher.singleFile?.let(FilePath::of)
    // jpackage's launcher is Contents/MacOS/<name> in the bundle.
    val launcher = Launcher.path?.let(FilePath::of) ?: return null
    return launcher.parent?.parent?.parent?.takeIf { it.name.endsWith(".app") }
}

internal actual val updateSystemName: String = run {
    val system = if (os.startsWith("Windows")) "windows" else if (os.startsWith("Mac")) "macos" else "linux"
    "$system-${if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"}"
}

internal actual fun environmentOf(name: String): String? = System.getenv(name)

internal actual fun launcherVariables(): Map<String, String> = PersonsEnvironment.LAUNCHERS.filter { System.getenv(it) != null }.associateWith { "" }

internal actual fun dateToday(): String = LocalDate.now().toString()

internal actual fun millisNow(): Long = System.currentTimeMillis()

internal actual fun processId(): Long = ProcessHandle.current().pid()

internal actual fun appendTo(file: FilePath, bytes: ByteArray) {
    Files.write(file.path, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
}

internal actual fun makeRunnable(file: FilePath) {
    if (!os.startsWith("Windows")) file.path.toFile().setExecutable(true, false)
}

internal actual fun linkFile(file: FilePath, other: FilePath): Boolean =
    os.startsWith("Linux") && runCatching { Files.createLink(other.path, file.path) }.isSuccess

internal actual fun personIsHere(): Boolean = Outside.allowed

internal actual fun startForPerson(command: List<String>) {
    Outside.start(command)
}

internal actual fun endRun(): Nothing = exitProcess(0)

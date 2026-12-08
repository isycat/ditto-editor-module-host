package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import toolkit.files.Product
import toolkit.lwjgl.NativeFunction
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Windows' place for a run off the screen: a private desktop (toolkit-single-native's desktop.h), on which Windows
 * composes and draws a process's windows as on any desktop, OpenGL and Vulkan among them, so captures read them, but
 * which no one sees and which takes no input. A process is on a desktop from its start, so what starts it makes the
 * desktop: an app's single-file launcher (single.c), the product's desktop program (desktop.c) for a build whose tasks open windows,
 * whose forked JVMs start on the build's desktop, or the app itself, started on the person's desktop, starting again
 * there through it ([startThere]). Linux's counterpart is the private X
 * display the build starts (ditto.gradle.HeadlessDisplay) and, on a person's display, [X11Hidden]; macOS has none yet.
 */
object PrivateDesktop {
    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** Whether this process runs on a private desktop the toolkit made: its desktop's name starts with `toolkit-`. */
    val here: Boolean by lazy { windows && name(null)?.startsWith(PREFIX) == true }

    /** Whether [window] stands on a private desktop the toolkit made: the desktop of the thread that made it. */
    fun holds(window: java.awt.Window): Boolean {
        val handle = toolkit.ui.WindowFrames.handleOf(window) ?: return false
        return windows && name(handle)?.startsWith(PREFIX) == true
    }

    /**
     * The name of the desktop of the thread that made the window [handle], or of the calling thread where null: the
     * desktop the process started on (the one STARTUPINFOW named), as no thread of it moves to another; null where unknown.
     */
    private fun name(handle: Long?): String? = runCatching {
        toolkit.lwjgl.LwjglSetup.ensure()
        org.lwjgl.system.Library.loadNative(PrivateDesktop::class.java, "org.lwjgl", "user32").use { user32 ->
            org.lwjgl.system.Library.loadNative(PrivateDesktop::class.java, "org.lwjgl", "kernel32").use { kernel32 ->
                val thread = if (handle == null) NativeFunction(kernel32.getFunctionAddress("GetCurrentThreadId"), NativeFunction.Type.UINT).call()
                else NativeFunction(user32.getFunctionAddress("GetWindowThreadProcessId"), NativeFunction.Type.UINT, NativeFunction.Type.POINTER, NativeFunction.Type.POINTER).call(handle, 0L)
                if (thread == 0L) return@runCatching null
                val desktop = NativeFunction(user32.getFunctionAddress("GetThreadDesktop"), NativeFunction.Type.POINTER, NativeFunction.Type.UINT).call(thread)
                if (desktop == 0L) return@runCatching null
                val information = NativeFunction(
                    user32.getFunctionAddress("GetUserObjectInformationW"), NativeFunction.Type.INT,
                    NativeFunction.Type.POINTER, NativeFunction.Type.INT, NativeFunction.Type.POINTER, NativeFunction.Type.UINT, NativeFunction.Type.POINTER,
                )
                MemoryStack.stackPush().use { stack ->
                    val room = 512
                    val text = stack.malloc(room)
                    val needed = stack.mallocInt(1)
                    if (information.call(desktop, UOI_NAME, MemoryUtil.memAddress(text), room.toLong(), MemoryUtil.memAddress(needed)) == 0L) null
                    else MemoryUtil.memUTF16(text)
                }
            }
        }
    }.getOrNull()

    /**
     * Runs this app again on a private desktop with [arguments], where it runs off the screen on Windows on the person's
     * desktop, as one started by its own launcher (not its single file) or by a tool is: its standard handles this
     * process's, and its exit code what this returns, which the caller ends with. Null where it runs here: not on Windows,
     * already on a private desktop, or where it cannot start again (as the app's own launcher only, or a Java started
     * with its options readable, starts it), which [toolkit.ui.OffScreen.install] then refuses.
     */
    fun startThere(arguments: Array<String>): Int? {
        if (!windows || here) return null
        val again = command() ?: return null
        val program = exe() ?: return null
        return ProcessBuilder(listOf(program.toString()) + again + arguments).inheritIO().start().waitFor()
    }

    /** This app as it was started, without its own arguments: its launcher, or its Java with its options, classes and main class. */
    private fun command(): List<String>? {
        System.getProperty("jpackage.app-path")?.let { return listOf(it) }
        return runCatching {
            val runtime = ProcessHandle.current().info().command().orElse(null) ?: return null
            val main = System.getProperty("sun.java.command")?.substringBefore(' ')?.takeIf { it.isNotEmpty() && !it.endsWith(".jar") } ?: return null
            listOf(runtime) + java.lang.management.ManagementFactory.getRuntimeMXBean().inputArguments + listOf("-cp", System.getProperty("java.class.path"), main)
        }.getOrNull()
    }

    /** The toolkit's desktop program (toolkit-single-native's toolkit-desktop.exe) as the product's (<product>-desktop), written out of this app's classes once per version of it, with the install (toolkit.files.Install). */
    private fun exe(): Path? {
        val bytes = PrivateDesktop::class.java.classLoader.getResourceAsStream("toolkit/single/native/windows-x86_64/toolkit-desktop.exe")?.use { it.readBytes() } ?: return null
        val key = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        val base = toolkit.files.Install.cache("desktop")
        val file = base.resolve("${Product.id}-desktop-$key.exe")
        if (Files.isRegularFile(file) && Files.size(file) == bytes.size.toLong()) return file
        Files.createDirectories(base)
        val partial = Files.createTempFile(base, "${Product.id}-desktop", ".partial")
        Files.write(partial, bytes)
        return runCatching { Files.move(partial, file, StandardCopyOption.ATOMIC_MOVE) }.fold({ file }, {
            Files.deleteIfExists(partial)
            // Another run wrote it first.
            file.takeIf { Files.isRegularFile(it) }
        })
    }

    private const val PREFIX = "toolkit-"
    private const val UOI_NAME = 2L
}

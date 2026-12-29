package toolkit.crash

import java.lang.management.ManagementFactory
import java.lang.management.ThreadInfo
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import toolkit.libraries.NativeLibraries

/**
 * The native crash handler (toolkit-crash-native/src/native/crash.c), for the platform it was built on, where
 * the native libraries load from (NativeLibraries). [loaded] is false where there is none (a dedicated server ships without it) or it would not load; crash
 * reports are then what Java and the JVM write, with the breadcrumbs.
 */
internal object NativeCrashHandler {
    val loaded: Boolean by lazy { runCatching { load() }.onFailure { System.err.println("crash reports: the native crash handler did not load: ${it.message}") }.getOrDefault(false) }

    /** Installs the handler, reporting into [directory] for [app], with the [breadcrumbs] a context keeps. */
    @JvmStatic
    external fun install(directory: String, app: String, breadcrumbs: ByteBuffer): Boolean

    /** Reads the breadcrumbs from [breadcrumbs] (a direct buffer in [CrashContext]'s layout) from now on. */
    @JvmStatic
    external fun retarget(breadcrumbs: ByteBuffer)

    /** Has [program] (toolkit-dump, dump.c) write the minidump of a crash, on Windows. */
    @JvmStatic
    external fun dumpWith(program: String)

    /** Writes every thread's native stack and the breadcrumbs into [directory], for [reason], and goes on. */
    @JvmStatic
    external fun report(directory: String, reason: String): Boolean

    /** The address of the function a library ends the process by ([Crashes.aborts]). */
    @JvmStatic
    external fun aborts(): Long

    /** Crashes the process as [kind] says (see [CrashKind]). */
    @JvmStatic
    external fun crashOnPurpose(kind: Int)

    /** Writes every Java thread's stack into [file]: the native handler calls it, from its own thread, after a crash. */
    @JvmStatic
    fun javaThreads(file: String) {
        runCatching { Files.writeString(Path.of(file), javaThreads()) }
    }

    /** Every Java thread's stack, with the locks each holds and waits for. */
    fun javaThreads(): String = buildString {
        val threads = ManagementFactory.getThreadMXBean()
        val infos = runCatching { threads.dumpAllThreads(threads.isObjectMonitorUsageSupported, threads.isSynchronizerUsageSupported) }
            .getOrElse { threads.dumpAllThreads(false, false) }
        append("Java threads, ").append(infos.size).append(", at ").append(java.time.LocalDateTime.now()).append("\n")
        for (info in infos.sortedBy { it.threadId }) append('\n').append(describe(info))
    }

    private fun describe(info: ThreadInfo): String = buildString {
        append('"').append(info.threadName).append("\" #").append(info.threadId)
        if (info.isDaemon) append(" daemon")
        append(' ').append(info.threadState)
        if (info.isInNative) append(" (in native code)")
        info.lockName?.let { append(", waiting for ").append(it) }
        info.lockOwnerName?.let { append(" held by \"").append(it).append('"') }
        append('\n')
        val monitors = info.lockedMonitors
        for ((depth, frame) in info.stackTrace.withIndex()) {
            append("    at ").append(frame).append('\n')
            for (monitor in monitors) if (monitor.lockedStackDepth == depth) append("      holding ").append(monitor).append('\n')
        }
        for (lock in info.lockedSynchronizers) append("    holding ").append(lock).append('\n')
    }

    private const val DUMP = "toolkit-dump.exe"

    private fun load(): Boolean {
        // Its debug symbols beside it, where the build kept them, so its own frames are named in its reports.
        val library = NativeLibraries.file(NativeCrashHandler::class.java, "toolkit/crash/native", "toolkit-crash", listOf("toolkit-crash.pdb", DUMP)) ?: return false
        System.load(library.toAbsolutePath().toString())
        // Beside the library in an app; where the build's own directories are the class path, in one of its own.
        if (NativeLibraries.platform().startsWith("windows")) {
            val dump = library.resolveSibling(DUMP).takeIf(Files::isRegularFile)
                ?: NativeCrashHandler::class.java.classLoader.getResource("toolkit/crash/native/${NativeLibraries.platform()}/$DUMP")
                    ?.takeIf { it.protocol == "file" }?.let { Path.of(it.toURI()) }
            if (dump != null) dumpWith(dump.toAbsolutePath().toString())
        }
        return true
    }
}

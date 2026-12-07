package toolkit.ui.host

import org.lwjgl.system.JNI
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup

/**
 * Keeps the interface's thread ahead of the cooks, loaders and compilers working beside it, all at normal priority, so
 * frames go on while they keep every core busy. The thread is raised rather than the work lowered, as a Java thread
 * below normal, passed over while the machine is busy, holds every other one at the next safepoint (the interface too),
 * where one above normal is only ever let in sooner. Raised in Windows' own priority, not Java's: a Java thread takes
 * its Java priority from the thread that starts it, and the interface starts pool threads (coroutines', the fork-join
 * pool's) that would then run above normal too; Windows starts every thread at normal. On macOS the thread's quality
 * of service is raised to user-interactive, the class macOS keeps for the thread that draws what the person sees, which
 * a thread may set on itself without privilege. Linux lets no ordinary program raise its own thread, so there the
 * desktop's RealtimeKit is asked to ([RealtimeKit], as sound servers ask it), which sets the thread to reset on fork
 * (the threads it starts run at normal) and its nice level to [LINUX_NICE]; where it is missing nothing changes.
 * Raised for every program on the toolkit: as [runApplication] starts its interface, so the first window's composition
 * runs ahead of what the program starts beside it, and on every frame ([InterfaceFrames]).
 */
internal object UiThreadPriority {
    /** Windows' THREAD_PRIORITY_ABOVE_NORMAL. */
    const val ABOVE_NORMAL = 1

    private class Kernel32 {
        init {
            LwjglSetup.ensure()
        }

        private val library = WindowsLibrary("kernel32")
        val currentThread = library.getFunctionAddress("GetCurrentThread")
        val setPriority = library.getFunctionAddress("SetThreadPriority")
        val getPriority = library.getFunctionAddress("GetThreadPriority")
    }

    /** Windows' own calls, where this is Windows and LWJGL reaches them; null elsewhere. */
    private val kernel32: Kernel32? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null
        else runCatching { Kernel32().takeIf { it.currentThread != 0L && it.setPriority != 0L && it.getPriority != 0L } }.getOrNull()
    }

    /** libSystem's quality-of-service calls on macOS; null elsewhere. */
    private class Qos {
        init {
            LwjglSetup.ensure()
        }

        private val system = org.lwjgl.system.macosx.MacOSXLibrary.create("/usr/lib/libSystem.B.dylib")
        val set = toolkit.lwjgl.NativeFunction(system.getFunctionAddress("pthread_set_qos_class_self_np"), toolkit.lwjgl.NativeFunction.Type.INT, toolkit.lwjgl.NativeFunction.Type.UINT, toolkit.lwjgl.NativeFunction.Type.INT)
        val self = toolkit.lwjgl.NativeFunction(system.getFunctionAddress("qos_class_self"), toolkit.lwjgl.NativeFunction.Type.UINT)
    }

    private val qos: Qos? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac")) null else runCatching { Qos() }.getOrNull()
    }

    /** QOS_CLASS_USER_INTERACTIVE. */
    private const val USER_INTERACTIVE = 0x21L

    /**
     * The interface thread's nice level on Linux: some 3 times the time a normal thread has when both want a core (the
     * kernel weighs each level 1.25 times the next), well within RealtimeKit's floor (-15) and short of the -11 sound
     * servers take, whose threads must never wait behind the interface's.
     */
    const val LINUX_NICE = -5

    private val linux = System.getProperty("os.name").orEmpty() == "Linux"

    /** The thread last raised, so a frame on it asks the system nothing. */
    @Volatile
    private var raised: Thread? = null

    /**
     * Raises the calling thread, the interface's, above normal: called every frame, as AWT starts its event thread anew
     * after one ended with nothing to do; a field read once it is.
     */
    fun keep() {
        val thread = Thread.currentThread()
        if (raised === thread) return
        qos?.let { mac ->
            if (mac.set.call(USER_INTERACTIVE, 0L) == 0L) raised = thread
            return
        }
        if (linux) {
            raised = thread
            // Asked on a thread of its own, so a bus slow to answer never holds a frame.
            val tid = RealtimeKit.thisThread()
            Thread({ runCatching { RealtimeKit.raise(tid, LINUX_NICE) } }, "raise the interface").apply {
                isDaemon = true
                start()
            }
            return
        }
        val calls = kernel32 ?: return
        if (JNI.invokePI(JNI.invokeP(calls.currentThread), ABOVE_NORMAL, calls.setPriority) != 0) raised = thread
    }

    /**
     * The calling thread's priority as the system schedules it (0 normal, [ABOVE_NORMAL] above): Windows' priority, or
     * on macOS user-interactive service and on Linux a nice level below 0 as above normal.
     */
    fun ofThisThread(): Int? {
        if (linux) return if (RealtimeKit.niceOfThisThread() < 0) ABOVE_NORMAL else 0
        qos?.let { mac -> return if (mac.self.call() == USER_INTERACTIVE) ABOVE_NORMAL else 0 }
        val calls = kernel32 ?: return null
        return JNI.invokePI(JNI.invokeP(calls.currentThread), calls.getPriority).takeIf { it != PRIORITY_ERROR }
    }

    /** What GetThreadPriority returns when it fails (THREAD_PRIORITY_ERROR_RETURN). */
    private const val PRIORITY_ERROR = 0x7FFFFFFF
}

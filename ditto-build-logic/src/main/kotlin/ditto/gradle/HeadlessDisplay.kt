package ditto.gradle

import org.gradle.api.Task
import org.gradle.api.invocation.Gradle
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.process.ProcessForkOptions
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * An X display for tasks that open windows (integration tests, packaging's first starts) on Linux: a private Xvfb,
 * started the first time a task asks and stopped as the build ends, on a machine with a desktop as on one without. X11
 * has nothing like Windows' private desktops, on which a window is never shown to anyone: a window AWT maps where its code
 * placed it is drawn there for a moment before it is moved off every screen ([toolkit.ui.OffScreen]), so on the
 * person's own display it would flash. Only where Xvfb is not installed does a task use the machine's display
 * ([DISPLAY], a server answering on it), its windows off the screen as best X11 can. Off Linux there is nothing to start.
 *
 * A private display has a window manager too where one is installed ([WINDOW_MANAGER], which cloud-native-setup.sh
 * installs): without one nothing maximises or iconifies a window, as on every desktop it does, so a test of a window's
 * state would have nothing to check.
 */
abstract class HeadlessDisplay : BuildService<BuildServiceParameters.None>, AutoCloseable {
    private var server: Process? = null
    private var manager: Process? = null
    private var name: String? = null

    /** The display tasks open windows on: the system's own, or a private one started now; null off Linux. */
    @Synchronized
    fun display(): String? {
        name?.let { return it }
        if (!linux) return null
        val xvfb = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, "Xvfb") }.firstOrNull { it.canExecute() }
        if (xvfb == null) {
            System.getenv("DISPLAY")?.takeIf { it.isNotBlank() && answers(it) }?.let { return it.also { name = it } }
            error("this Linux machine has no display, and no Xvfb to open windows on (install the xvfb package)")
        }
        // One at a time, or two displays starting together would take the same number.
        return synchronized(STARTING) { start(xvfb) }
    }

    private fun start(xvfb: File): String {
        // The first number no X server uses on this machine.
        val number = (90..199).first { !File("/tmp/.X11-unix/X$it").exists() && !File("/tmp/.X$it-lock").exists() }
        // -noreset: an X server resets as its last client leaves, and a client that comes as it resets cannot open the
        // display. Every look at this one (whether it takes connections, whether its window manager is up, a test's
        // xprop) is such a client, so without it the window manager starting next failed now and then ("Failed to open
        // the display"), and the build's windows had none.
        val started = ProcessBuilder(xvfb.absolutePath, ":$number", "-screen", "0", "1920x1080x24", "-nolisten", "tcp", "-noreset")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val socket = File("/tmp/.X11-unix/X$number")
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(STARTING_SECONDS)
        while (!socket.exists()) {
            check(started.isAlive) { "Xvfb :$number ended as it started (exit ${started.exitValue()})" }
            check(System.nanoTime() < until) { "Xvfb :$number had not started after $STARTING_SECONDS s" }
            Thread.sleep(20)
        }
        server = started
        // Its socket there is not yet its taking connections: a window manager started before is gone as it finds no display.
        while (!answers(":$number")) {
            check(started.isAlive) { "Xvfb :$number ended as it started (exit ${started.exitValue()})" }
            check(System.nanoTime() < until) { "Xvfb :$number took no connection after $STARTING_SECONDS s" }
            Thread.sleep(20)
        }
        manager = windowManager(":$number")
        return ":$number".also { name = it }
    }

    /** Whether [display] is a private one started for the build, where no one's own pointer or screen is. */
    @Synchronized
    fun isPrivate(): Boolean = server != null

    /**
     * [WINDOW_MANAGER], if it is installed, started on [display] and waited for until it says it is the display's
     * (`_NET_SUPPORTING_WM_CHECK` on the root window, and the states it lists in `_NET_SUPPORTED`, which AWT reads once as it
     * first starts, and a window manager that was not yet listing them would have it find none); null where
     * none is installed or it does not start, and the tests of windows' states leave that part out as they do without one.
     */
    private fun windowManager(display: String): Process? {
        fun installed(name: String) = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, name) }.firstOrNull { it.canExecute() }
        val path = installed(WINDOW_MANAGER) ?: return null
        val started = ProcessBuilder(path.absolutePath).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .apply { environment()["DISPLAY"] = display }.start()
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(STARTING_SECONDS)
        val xprop = installed("xprop")
        while (started.isAlive && System.nanoTime() < until) {
            if (xprop == null) {
                Thread.sleep(SETTLE_MILLIS)
                return started
            }
            val asked = ProcessBuilder(xprop.absolutePath, "-display", display, "-root", "_NET_SUPPORTING_WM_CHECK", "_NET_SUPPORTED").redirectErrorStream(true).start()
            val said = asked.inputStream.bufferedReader().readText()
            if (said.contains("window id") && said.contains("_NET_WM_STATE_MAXIMIZED_HORZ")) return started
            Thread.sleep(20)
        }
        started.destroyForcibly()
        return null
    }

    override fun close() {
        manager?.let { process ->
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        manager = null
        server?.let { process ->
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        server = null
        name = null
    }

    companion object {
        /**
         * Whether an X server answers on [display]: for one on this machine (`:99`, `:0.0`), whether its socket takes a
         * connection, as a socket left behind by a server that ended (a container's Xvfb gone, its lock and socket kept)
         * takes none, and a program opening a window there finds no display. One on another machine is taken as given.
         */
        internal fun answers(display: String): Boolean {
            val local = Regex("""(?:unix)?:(\d+)(?:\.\d+)?""").matchEntire(display) ?: return true
            val socket = java.net.UnixDomainSocketAddress.of("/tmp/.X11-unix/X${local.groupValues[1]}")
            return runCatching { java.nio.channels.SocketChannel.open(java.net.StandardProtocolFamily.UNIX).use { it.connect(socket) } }.isSuccess
        }

        private const val NAME = "headlessDisplay"
        private val STARTING = Any()
        private const val STARTING_SECONDS = 10L
        private const val SETTLE_MILLIS = 500L

        /** The window manager a private display gets: Openbox, a small one that follows the window-state conventions AWT asks by. */
        private const val WINDOW_MANAGER = "openbox"
        private val linux = System.getProperty("os.name").orEmpty().startsWith("Linux")

        fun of(gradle: Gradle): Provider<HeadlessDisplay> = gradle.sharedServices.registerIfAbsent(NAME, HeadlessDisplay::class.java) {}

        /** One that [task] has to itself. */
        fun own(task: Task): Provider<HeadlessDisplay> = task.project.gradle.sharedServices.registerIfAbsent(NAME + task.path, HeadlessDisplay::class.java) {}

        /** [environment] with DISPLAY set to the display windows open on, where this is Linux. */
        fun into(service: Provider<HeadlessDisplay>, environment: MutableMap<String, String>) {
            service.get().display()?.let { environment["DISPLAY"] = it }
            if (service.get().isPrivate()) environment[PRIVATE] = "1"
        }

        /**
         * Set (to 1) for a process whose windows open on a private display: there a test may move the pointer and press
         * keys, as nowhere else, where they are those of whoever uses the machine.
         */
        const val PRIVATE = "TOOLKIT_PRIVATE_DISPLAY"
    }
}

/** Makes this task's process open its windows on [HeadlessDisplay]'s display, on Linux. */
fun Task.opensWindows() {
    val service = HeadlessDisplay.of(project.gradle)
    usesService(service)
    doFirst {
        val fork = this as? ProcessForkOptions ?: return@doFirst
        service.get().display()?.let { fork.environment("DISPLAY", it) }
        if (service.get().isPrivate()) fork.environment(HeadlessDisplay.PRIVATE, "1")
    }
}

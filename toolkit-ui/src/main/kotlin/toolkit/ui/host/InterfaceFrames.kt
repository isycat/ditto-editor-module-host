@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.ui.platform.FrameRecomposer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.Platform
import java.awt.EventQueue

/**
 * An application's interface frames: one composition clock for every [SceneWindow], run on AWT's event thread as
 * Compose's own windows run theirs, so the interface's code lives where it always has. A frame advances the clock
 * once, then lays out and draws each window that changed, and presents them all at once; the next waits for the
 * compositor to show those, on a thread of its own, so AWT's event thread never waits for the screen.
 */
internal object InterfaceFrames {
    /** The composition every window's scene composes in, and the clock its animations and frame waits run on. */
    val recomposer: FrameRecomposer by lazy { FrameRecomposer(Dispatchers.Swing, ::request) }

    /** The windows shown, in the order they were. On AWT's event thread. */
    private val windows = ArrayList<SceneWindow>()

    /** The drawings the windows' views ask to be made off screen before they need them: one GPU context, one warm-up. */
    val warmUp = toolkit.ui.GpuWarmUp()

    /** Frames drawn and presented, for tests and timings. */
    @Volatile
    var frames = 0L
        private set

    /** True while a frame runs: what a scene asks for while it lays out and draws is looked at after it. */
    var rendering = false
        private set

    /** Something that looks, as each frame starts, at whether it has something new to draw. */
    fun interface Watcher {
        fun frameStarts()
    }

    private val watchers = LinkedHashSet<Watcher>()

    /** Has [watcher] look as every frame starts, until [unwatch]. */
    fun watch(watcher: Watcher) {
        watchers += watcher
    }

    fun unwatch(watcher: Watcher) {
        watchers -= watcher
    }

    /** What is to run as the frame ends, after every window has handed its picture over. */
    private val ending = ArrayList<() -> Unit>()

    /**
     * Runs [block] as this frame ends, or the next if none is running, once every window drawn has handed its picture
     * to the compositor, with the interface's OpenGL context current: work it submits comes after all they drew.
     */
    fun afterFrame(block: () -> Unit) {
        ending += block
    }

    /** Runs what waits for the frame's end now, with [window]'s surface current, as a window closes. */
    internal fun endFrame(window: SceneWindow) {
        if (ending.isEmpty()) return
        window.makeCurrent()
        runEnding()
    }

    private fun runEnding() {
        while (ending.isNotEmpty()) {
            val blocks = ending.toTypedArray()
            ending.clear()
            for (block in blocks) block()
        }
    }

    /** The interface's thread, as the frame scheduler and its clocks run on it. */
    private val ui = kotlinx.coroutines.CoroutineScope(Dispatchers.Swing + kotlinx.coroutines.SupervisorJob())

    /**
     * When frames run (toolkit-frames, docs/frames.md): at most once a refresh, whatever a frame drew, and only while
     * something asks. Off the screen refreshes are told by time alone.
     */
    private val scheduler = toolkit.frames.FrameScheduler(
        ui,
        if (toolkit.ui.OffScreen.running) toolkit.frames.TimedRefreshes(ui, System::nanoTime) else SystemRefreshes,
        System::nanoTime,
        ::frame,
    ).apply {
        // Frames that draw nothing and ask for another, one after another, change nothing on screen: what asks is
        // recorded, in what a crash report keeps, and cleared once frames draw again.
        onStuck = { stuck -> asking.set(if (stuck) "frames drew nothing and asked again: ${askers()}" else "") }
    }

    fun add(window: SceneWindow) {
        windows += window
        request()
    }

    fun remove(window: SceneWindow) {
        windows -= window
    }

    /** Asks for a frame, from any thread. */
    fun request() = scheduler.request()

    /**
     * What hears the application running ([runApplication]) fail where it cannot go on: its composition failing, or a
     * window of it that cannot be made. It ends with the failure, as Compose's own `application` does; with none
     * running, the failure goes on to AWT's thread as before. On AWT's event thread.
     */
    var onFailure: ((Throwable) -> Unit)? = null

    /** [failure] ends the application running ([onFailure]), or is thrown on where none runs. */
    fun fail(failure: Throwable) {
        val hearer = onFailure ?: throw failure
        hearer(failure)
    }

    private fun frame(nanos: Long): toolkit.frames.FrameEnd {
        UiThreadPriority.keep()
        var presented = false
        rendering = true
        try {
            try {
                recomposer.performFrame(nanos)
            } catch (failure: Throwable) {
                // A composition that failed composes nothing again: the application it belongs to ends with the
                // failure rather than waiting on it for ever.
                fail(failure)
                return toolkit.frames.FrameEnd(drew = false, again = false)
            }
            // After the frame's composition, as views drawn in it have drawn their pictures.
            for (watcher in watchers.toTypedArray()) watcher.frameStarts()
            for (window in windows.toTypedArray()) presented = window.render() or presented
            if (ending.isNotEmpty() && windows.isNotEmpty()) {
                if (!presented) windows.first().makeCurrent()
                runEnding()
            }
        } finally {
            rendering = false
        }
        if (presented) frames++
        return toolkit.frames.FrameEnd(drew = presented, again = recomposer.hasPendingWork() || windows.any { it.wantsFrame() })
    }

    /** What asks for frames: the composition's work, and each window's drawing state. */
    private fun askers(): String = "composition work ${recomposer.hasPendingWork()}; " + windows.joinToString("; ") { it.drawState() }

    private val asking = toolkit.crash.Crashes.context.value("interface frames")

    /** dwmapi's DwmFlush, which waits for the compositor's next composition; 0 where there is none. */
    private val flush: Long by lazy {
        if (Platform.get() != Platform.WINDOWS) 0L
        else runCatching { Library.loadNative(InterfaceFrames::class.java, "org.lwjgl", "dwmapi").getFunctionAddress("DwmFlush") }.getOrDefault(0L)
    }

    /** The screen's refreshes, where the system tells them: X11's (Present) and macOS's (a display link), DwmFlush's counterparts. */
    @Volatile private var refreshes: ScreenRefreshes? = when (Platform.get()) {
        Platform.LINUX -> X11Vblank.open()
        Platform.MACOSX -> MacRefreshes.open()
        else -> null
    }

    /**
     * The screen's refreshes as the system tells them (DwmFlush, X11's Present, macOS's display link), waited for on a
     * thread of their own so AWT's thread never waits for the screen; where none comes, a refresh's time.
     */
    private object SystemRefreshes : toolkit.frames.RefreshClock {
        /** A tick to give at the next refresh, or [REST]. At most one of each is ever waiting. */
        private val asks = java.util.concurrent.ArrayBlockingQueue<Any>(2)

        private val REST = Any()

        private val waiter = Thread(::waitForTicks, "interface refreshes").apply {
            isDaemon = true
            start()
        }

        override fun tickOnce(onTick: () -> Unit) {
            check(asks.offer(onTick)) { "a tick asked for twice" }
        }

        override fun rest() {
            asks.offer(REST)
        }

        private fun waitForTicks() {
            var last = 0L
            while (true) {
                val ask = asks.take()
                if (ask === REST) {
                    // No frame is wanted: no refresh is watched for until one is.
                    refreshes?.rest()
                    continue
                }
                if (!waitForComposition()) {
                    val wait = last + intervalNanos - System.nanoTime()
                    if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                }
                last = System.nanoTime()
                @Suppress("UNCHECKED_CAST")
                EventQueue.invokeLater(ask as () -> Unit)
            }
        }
    }

    /** Waits for the compositor's next composition, on the refreshes' thread; false where none came to wait for. */
    private fun waitForComposition(): Boolean {
        if (flush != 0L) return JNI.callI(flush) == 0
        val clock = refreshes ?: return false
        if (clock.next()) return true
        // A connection gone (the server ended) paces by time from then on.
        if (!clock.alive) {
            refreshes = null
            runCatching { clock.close() }
        }
        return false
    }
}

/** The screen's refreshes, as the system tells them: what paces the interface's frames where there is no DwmFlush. */
internal interface ScreenRefreshes : AutoCloseable {
    /**
     * Waits for the screen's next refresh to begin, for at most a tenth of a second: true at the refresh, false where
     * none came in that time (a screen asleep gives none), the caller then pacing by time.
     */
    fun next(): Boolean

    /** Whether it still tells refreshes: one whose connection is gone tells no more. */
    val alive: Boolean

    /** The interface rests, asking for no frame: nothing need be watched until [next] is called again. */
    fun rest() {}
}

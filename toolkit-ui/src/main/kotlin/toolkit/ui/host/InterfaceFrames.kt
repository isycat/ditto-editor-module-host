@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.ui.platform.FrameRecomposer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.Platform
import java.awt.EventQueue
import java.util.concurrent.ArrayBlockingQueue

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

    /** A frame asked for; holds one, as any number of asks before a frame make one. */
    private val asked = ArrayBlockingQueue<Unit>(1)

    /** A frame's end, and whether it presented anything. */
    private val ended = ArrayBlockingQueue<Boolean>(1)

    private val pacer = Thread(::pace, "interface frames").apply {
        isDaemon = true
        start()
    }

    fun add(window: SceneWindow) {
        windows += window
        request()
    }

    fun remove(window: SceneWindow) {
        windows -= window
    }

    /** Asks for a frame, from any thread. */
    fun request() {
        asked.offer(Unit)
    }

    /**
     * Runs frames as they are asked for: at once after a rest, and otherwise once the compositor has shown the frame
     * before, or a refresh's time after the frame before began where it showed nothing and asked for another, so frames
     * never run more often than the screen shows, whatever asks for them.
     */
    private fun pace() {
        var last = 0L
        // Whether the frame before left no composition to wait for (it presented nothing and asked for this one, no
        // screen shows the windows, or the system told no composition): this one is paced by time.
        var timed = false
        while (true) {
            if (asked.poll(REST_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS) == null) {
                // Resting: no refresh is waited for until a frame is asked for again.
                refreshes?.rest()
                asked.take()
            }
            if (timed) {
                val wait = last + REFRESH_NANOS - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            }
            last = System.nanoTime()
            EventQueue.invokeLater(::frame)
            val presented = ended.take()
            timed = toolkit.ui.OffScreen.running || if (presented) !waitForComposition() else askedAgain
        }
    }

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

    private fun frame() {
        asked.poll()
        askedAgain = false
        UiThreadPriority.keep()
        var presented = false
        try {
            rendering = true
            try {
                try {
                    recomposer.performFrame(System.nanoTime())
                } catch (failure: Throwable) {
                    // A composition that failed composes nothing again: the application it belongs to ends with the
                    // failure rather than waiting on it for ever.
                    fail(failure)
                    return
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
            val composing = recomposer.hasPendingWork()
            val again = composing || windows.any { it.wantsFrame() }
            if (again) request()
            // Frames that draw nothing and ask for another, one after another, change nothing on screen: what asks is
            // recorded once, in what a crash report keeps, and cleared once frames draw again.
            askedAgain = again
            if (!presented && again) {
                if (++idle == IDLE_NOTED) asking.set("frames drew nothing and asked again: composition work $composing; " + windows.joinToString("; ") { it.drawState() })
            } else {
                if (idle >= IDLE_NOTED) asking.set("")
                idle = 0
            }
        } finally {
            ended.offer(presented)
        }
    }

    /** Whether the frame that ended last asked for another: read by the pacing thread once the frame has ended. */
    @Volatile
    private var askedAgain = false

    /** Frames in a row that drew nothing and asked for another. On AWT's event thread. */
    private var idle = 0

    /** How many such frames are recorded ([asking]): two seconds' at a refresh's pace. */
    private const val IDLE_NOTED = 120

    private val asking = toolkit.crash.Crashes.context.value("interface frames")

    private const val REFRESH_NANOS = 16_666_667L

    /** How long the interface asks for no frame before it rests ([ScreenRefreshes.rest]). */
    private const val REST_MILLIS = 1_000L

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

    /** Waits for the compositor's next composition, on the pacing thread; false where none came to wait for. */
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

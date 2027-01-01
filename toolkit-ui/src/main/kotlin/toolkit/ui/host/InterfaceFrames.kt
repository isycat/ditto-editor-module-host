@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package toolkit.ui.host

import androidx.compose.ui.platform.FrameRecomposer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import org.lwjgl.system.JNI
import org.lwjgl.system.Library
import org.lwjgl.system.Platform

/**
 * An application's interface frames: one composition clock for every [SceneWindow], run on AWT's event thread as
 * Compose's own windows run theirs, so the interface's code lives where it always has. A frame advances the clock
 * once, then lays out and draws each window that changed, and presents them all at once; the next waits for the
 * compositor to show those, on a thread of its own, so AWT's event thread never waits for the screen.
 */
internal object InterfaceFrames {
    /**
     * The composition every window's scene composes in, and the clock its animations and frame waits run on. An effect or
     * a scope of a window that fails ends it, for every window: the application it belongs to ends with the failure. A
     * failure that ends only its own work, as under a supervisor job, goes to its thread's handler as elsewhere.
     */
    val recomposer: FrameRecomposer by lazy {
        val failing = kotlinx.coroutines.CoroutineExceptionHandler { _, failure ->
            val thread = Thread.currentThread()
            if (recomposer.compositionContext.effectCoroutineContext[kotlinx.coroutines.Job]?.isActive == false) java.awt.EventQueue.invokeLater { fail(failure) }
            else thread.uncaughtExceptionHandler?.uncaughtException(thread, failure)
        }
        FrameRecomposer(Dispatchers.Swing + failing, ::request)
    }

    /** [recomposer]'s own: its pending work is the composition's and its effects' frame waits, not its loop's tasks. */
    private val composer: androidx.compose.runtime.Recomposer by lazy { recomposer.compositionContext as androidx.compose.runtime.Recomposer }

    /** What tells whether laying out calls for composing again while an animation runs. */
    private val layoutWrites by lazy { LayoutWrites(composer) }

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

    /** Takes every window away without closing it, where the composition its content is of has failed. */
    fun dropWindows() {
        for (window in windows.toTypedArray()) window.drop()
        windows.clear()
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
    private val ui = kotlinx.coroutines.CoroutineScope(
        Dispatchers.Swing + kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.CoroutineExceptionHandler { _, failure ->
            // A failure in what schedules the frames may leave no frame to come: kept in a report, then handled as before.
            val thread = Thread.currentThread()
            toolkit.crash.Crashes.exception(thread, failure, ends = false)
            thread.uncaughtExceptionHandler?.uncaughtException(thread, failure)
        },
    )

    /**
     * What reports an interface that stops answering, as it happens: a frame asked for that never runs, or one that never
     * ends; at most [STALL_REPORTS] a run, as a machine at full load may hold it up more than once.
     */
    private val watch = FrameWatch("interface watch") { reason ->
        if (!failed && stallReports.incrementAndGet() <= STALL_REPORTS) toolkit.crash.Crashes.report("the interface stopped answering: $reason", "stall")
    }

    /** Whether the application running has failed ([runApplication]): what it does as it ends holds no interface up. */
    @Volatile
    var failed = false

    private val stallReports = java.util.concurrent.atomic.AtomicInteger()

    private const val STALL_REPORTS = 3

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

    /** [SceneWindow.show] sets a window up: its scene made and first composed, which the watch does not time. */
    fun windowSetsUp() = watch.windowSetsUp()

    fun add(window: SceneWindow) {
        windows += window
        request()
    }

    fun remove(window: SceneWindow) {
        windows -= window
    }

    /** Runs [task] in the time between frames ([toolkit.frames.FrameScheduler.idle]); on AWT's event thread. */
    fun idle(task: toolkit.frames.IdleTask, urgent: Boolean) = scheduler.idle(task, urgent)

    /** Asks for a frame, from any thread. */
    fun request() {
        watch.asked()
        scheduler.request()
    }

    /**
     * What hears the application running ([runApplication]) fail where it cannot go on: its composition failing, a window
     * of it that cannot be made, or one that fails to lay out, or goes on failing to draw. It
     * ends with the failure, as Compose's own `application` does; with none running, the failure goes on to AWT's thread as before. On AWT's event thread.
     */
    var onFailure: ((Throwable) -> Unit)? = null

    /** [failure] ends the application running ([onFailure]), or is thrown on where none runs. */
    fun fail(failure: Throwable) {
        val hearer = onFailure ?: throw failure
        hearer(failure)
    }

    private fun frame(nanos: Long): toolkit.frames.FrameEnd {
        watch.frameStarts()
        var end: toolkit.frames.FrameEnd? = null
        try {
            return runFrame(nanos).also { end = it }
        } finally {
            watch.frameEnds(end?.again == true)
        }
    }

    /**
     * Runs [work], [window]'s part of the frame at [nanos]; false where it fails, which leaves the other windows to
     * theirs. A drawing that fails may pass, as with a document that is changing: it is reported once, and the window
     * shows its last picture and tries again each frame. Where it does not pass ([SceneWindow.frameFailed]) the window
     * would stand frozen, still taking keys and clicks for what it no longer shows: that ends the application ([fail]).
     */
    private inline fun tried(window: SceneWindow, nanos: Long, work: SceneWindow.() -> Boolean): Boolean = try {
        window.work()
    } catch (failure: Throwable) {
        val how = window.frameFailed(nanos)
        if (how == SceneWindow.FrameFailure.LASTING && onFailure != null) fail(window.causeOf(failure))
        else if (how != SceneWindow.FrameFailure.AGAIN) {
            val thread = Thread.currentThread()
            toolkit.crash.Crashes.exception(thread, failure, ends = false)
            thread.uncaughtExceptionHandler?.uncaughtException(thread, failure)
        }
        false
    }

    private fun runFrame(nanos: Long): toolkit.frames.FrameEnd {
        // Its application is ending: nothing is composed or drawn under what the program does meanwhile.
        if (failed) return toolkit.frames.FrameEnd(drew = false, again = false)
        UiThreadPriority.keep()
        var presented = false
        rendering = true
        // Where the frame's time goes, read from the clock only for a program that asked (InterfacePhases).
        val times = PhaseTimes(InterfacePhases.measured, System::nanoTime)
        try {
            try {
                recomposer.performFrame(nanos)
            } catch (failure: Throwable) {
                // A composition that failed composes nothing again: the application it belongs to ends with the
                // failure rather than waiting on it for ever.
                fail(failure)
                return toolkit.frames.FrameEnd(drew = false, again = false)
            }
            // Whether the composition is settled for this frame: nothing to recompose and no effect waiting on a frame (an
            // animation running leaves one, for the next frame).
            val settled = !composer.hasPendingWork
            // After the frame's composition, as views drawn in it have drawn their pictures.
            for (watcher in watchers.toTypedArray()) watcher.frameStarts()
            times.composed()
            val shown = windows.toTypedArray()
            var laid = false
            fun layAllOut() {
                for (window in shown) laid = tried(window, nanos) { layOut() } or laid
            }
            // State that layout wrote (a popup shows once its anchor is placed, Compose 1.13's Popup) is composed and laid
            // out again before anything draws, so what it changes shows in this frame and not the next. An animation
            // running, as a button's fading after a press, always leaves work pending, for the next frame: then only what
            // a composition reads counts, so an animation alone costs one turn a frame, and an apply of the global snapshot.
            val again = if (settled) {
                layAllOut()
                if (laid) androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                laid && composer.hasPendingWork
            } else layoutWrites.readAfter(::layAllOut)
            times.laid()
            if (again) {
                try {
                    recomposer.performFrame(nanos)
                } catch (failure: Throwable) {
                    fail(failure)
                    return toolkit.frames.FrameEnd(drew = false, again = false)
                }
                times.composed()
                for (window in shown) tried(window, nanos) { layOut() }
                times.laid()
            }
            for (window in shown) presented = tried(window, nanos) { draw() } or presented
            if (failed) return toolkit.frames.FrameEnd(drew = false, again = false)
            if (ending.isNotEmpty() && windows.isNotEmpty()) {
                if (!presented) windows.first().makeCurrent()
                runEnding()
            }
            times.drawn()
        } finally {
            rendering = false
            times.end()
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

    /** The compositor's next composition, waited for a tenth of a second at most, as X11's and macOS's refreshes are; null where there is no compositor. */
    private val composition: BoundedWait? by lazy { if (flush == 0L) null else BoundedWait("compositor frames", LONGEST_REFRESH_NANOS) { JNI.callI(flush) == 0 } }

    /** A 10 Hz screen's refresh. */
    private const val LONGEST_REFRESH_NANOS = 100_000_000L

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
    private object SystemRefreshes : toolkit.frames.RefreshClock by RefreshWaiter(
        "interface refreshes",
        waitForRefresh = ::waitForRefresh,
        rested = { refreshes?.rest() },
        // Through the interface's scope, whose failures are reported.
        deliver = { tick -> ui.launch { tick.run() } },
    )

    /** The time of the last refresh waited for; on the refreshes' thread. */
    private var lastRefresh = 0L

    /** Waits for the screen's next refresh, or a refresh's time after the last where the system tells none. */
    private fun waitForRefresh() {
        if (!waitForComposition()) {
            val wait = lastRefresh + intervalNanos - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
        }
        lastRefresh = System.nanoTime()
    }

    private val intervalNanos: Long get() = toolkit.frames.RefreshClock.SIXTY_HERTZ

    /** Waits for the compositor's next composition, on the refreshes' thread; false where none came to wait for. */
    private fun waitForComposition(): Boolean {
        composition?.let { return it.next() }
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

/**
 * A [toolkit.frames.RefreshClock] whose refreshes are waited for on a thread of its own, [name]d: a tick asked for is
 * handed to [deliver] (the interface thread) after [waitForRefresh] returns; a rest asked for while no tick is wanted
 * calls [rested] there. What is wanted is held as state, not as a queue of asks: however long the thread is kept from
 * running (a machine at full load), a tick asked for is never refused nor lost, and rests asked for meanwhile make one,
 * or none where a tick was asked for after them.
 *
 * Once a tick is given, the next refresh is waited for while its frame runs: a frame that asks for another after that
 * refresh came has its tick at once, and one that asks before it has it at the refresh. Waited for only from the
 * frame's end, a refresh that came as the frame ended was missed, and every frame of more than about half a refresh
 * waited for the one after: 240 Hz drew 120 frames a second, or 80 (2026-12-13).
 */
internal class RefreshWaiter(
    name: String,
    private val waitForRefresh: () -> Unit,
    private val rested: () -> Unit,
    private val deliver: (Runnable) -> Unit,
) : toolkit.frames.RefreshClock {
    private val lock = Object()

    /** The tick to give at the next refresh; none while none is asked for. Under [lock]. */
    private var tick: (() -> Unit)? = null

    /** Whether a rest is asked for and not yet told to [rested]. Under [lock]. */
    private var resting = false

    /** Whether the refresh after the tick given last is still to be waited for, its frame running. Under [lock]. */
    private var following = false

    /** Whether that refresh came before the frame asked for another tick: the next is due at once. Under [lock]. */
    private var passed = false

    /** Whether a tick asked for now is given at once, its refresh having come: what a test waits for. */
    internal val dueAtOnce: Boolean get() = synchronized(lock) { passed }

    init {
        Thread(::waitForTicks, name).apply {
            isDaemon = true
            start()
        }
    }

    override fun tickOnce(onTick: () -> Unit) {
        val due = synchronized(lock) {
            check(tick == null) { "a tick asked for twice" }
            // A frame is wanted again: the rest asked for before it no longer holds.
            resting = false
            if (passed) {
                passed = false
                // Its frame runs from now: the next refresh is waited for meanwhile, as for a tick given at a refresh.
                following = true
                lock.notifyAll()
                true
            } else {
                tick = onTick
                lock.notifyAll()
                false
            }
        }
        if (due) deliver(Runnable(onTick))
    }

    override fun rest() = synchronized(lock) {
        if (tick != null) return
        resting = true
        passed = false
        lock.notifyAll()
    }

    private fun waitForTicks() {
        while (true) {
            val rest = synchronized(lock) {
                while (tick == null && !resting && !following) lock.wait()
                (tick == null && resting).also { if (it) { resting = false; following = false } }
            }
            if (rest) {
                // No frame is wanted: no refresh is watched for until one is.
                rested()
                continue
            }
            waitForRefresh()
            val given = synchronized(lock) {
                val ask = tick
                // Taken only once its refresh came, so it is asked for once until it has been given.
                tick = null
                if (ask == null && following && !resting) passed = true
                following = ask != null
                ask
            }
            given?.let { deliver(Runnable(it)) }
        }
    }
}

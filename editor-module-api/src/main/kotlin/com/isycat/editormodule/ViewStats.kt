package com.isycat.editormodule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One view's own frame rate and costs, for the stats over it: the frames it presented a second, the time between them
 * with the shortest and the longest, the processor's time preparing and recording each, the GPU's time from the
 * renderer's and the environment's own timestamps, the draws and triangles it recorded, its slowest passes, and the
 * parts of its frame over their budgets.
 *
 * The view reports each frame it presents ([presented]), and the editor's loop ticks it every frame ([tick]), so a view
 * that stops drawing reads as idle. The numbers are averaged over a window of about half a second and published as
 * [shown] once it ends, so they read steadily and their text is made a couple of times a second; a frame adds to
 * arrays and allocates nothing. An idle view publishes once, then nothing until it draws again.
 */
class ViewStats(val parts: List<Part>, private val windowNanos: Long = WINDOW_NANOS) {
    /**
     * A part of the view's frame it times: a pass on the GPU, or the processor's time where not [gpu]; one the GPU does
     * inside another part, as the environment draws its terrain inside the renderer's passes, is not [counted] again in
     * the frame's GPU time.
     */
    class Part(val name: String, val gpu: Boolean = true, val counted: Boolean = true)

    val passNames: List<String> = parts.map { it.name }

    /** Each part's budget a frame in milliseconds, NaN where it has none; the view sets them as it learns them. */
    val budgets = DoubleArray(parts.size) { Double.NaN }

    /** What the stats show for the window that ended last. */
    class Readout(
        /** Frames presented a second over the window. */
        val framesPerSecond: Double,
        /** The time between presented frames: average, shortest and longest, in milliseconds; NaN with none. */
        val frameMilliseconds: Double,
        val shortestMilliseconds: Double,
        val longestMilliseconds: Double,
        /** The processor's time preparing and recording a frame, in milliseconds; NaN with no frames. */
        val cpuMilliseconds: Double,
        /** The GPU's time for a frame's passes, in milliseconds; NaN while its timestamps are unknown. */
        val gpuMilliseconds: Double,
        /** Draws and triangles recorded a frame. */
        val draws: Long,
        val triangles: Long,
        /** The slowest passes on the GPU, slowest first, at most [TOP_PASSES]. */
        val passes: List<Pass>,
        /** Whether the editor rested in the background during the window, holding the view back: not its own pace. */
        val rested: Boolean = false,
        /** The parts over their budgets, the furthest over first, at most [TOP_PASSES]. */
        val overBudget: List<Over> = emptyList(),
    ) {
        /** Whether the view presented nothing in the window. */
        val idle: Boolean get() = framesPerSecond == 0.0
    }

    /** One of the view's passes and its GPU time in milliseconds. */
    class Pass(val name: String, val milliseconds: Double)

    /** A part of the view's frame that took [milliseconds], over its [budget]. */
    class Over(val name: String, val milliseconds: Double, val budget: Double)

    /** The last window's numbers; null until a window has ended. */
    var shown: Readout? by mutableStateOf(null)
        private set

    /**
     * Milliseconds of each of [parts], as the view read them while recording the frame it presents next; NaN for one not
     * known. The view fills it; [presented] takes it and marks it unknown again.
     */
    val passTimes = DoubleArray(passNames.size) { Double.NaN }

    /** Its last frames, one by one, always kept ([FrameRecord]), and when they were last saved ([FrameRecords]). */
    val record = FrameRecord()
    val recordSaved = FrameRecords.Saved()
    private var resting = false

    private val passSums = DoubleArray(passNames.size)
    private val passFrames = IntArray(passNames.size)
    private var windowStart = 0L
    private var started = false
    private var lastPresent = 0L
    private var presentedBefore = false
    private var frames = 0
    private var intervals = 0
    private var intervalSum = 0L
    private var shortest = Long.MAX_VALUE
    private var longest = 0L
    private var cpuSum = 0L
    private var gpuSum = 0.0
    private var gpuFrames = 0
    private var drawSum = 0L
    private var triangleSum = 0L
    private var rested = false

    /**
     * Adds a frame the view presented at [nowNanos], whose preparing and recording took [cpuNanos] of the processor,
     * recording [draws] draws of [triangles] triangles, with the pass times in [passTimes]; handing it to the window
     * took [handingNanos] ([FrameRecord.add]).
     */
    fun presented(nowNanos: Long, cpuNanos: Long, draws: Long, triangles: Long, handingNanos: Long = 0L) {
        if (!started) start(nowNanos)
        frames++
        // A frame after a pause longer than the window ends a pause, not a frame: the view draws only after a change.
        if (presentedBefore && nowNanos - lastPresent <= windowNanos) {
            val interval = nowNanos - lastPresent
            intervals++
            intervalSum += interval
            if (interval < shortest) shortest = interval
            if (interval > longest) longest = interval
        }
        lastPresent = nowNanos
        presentedBefore = true
        cpuSum += cpuNanos
        drawSum += draws
        triangleSum += triangles
        var gpu = 0.0
        var known = false
        for (i in passTimes.indices) {
            val milliseconds = passTimes[i]
            if (!milliseconds.isFinite()) continue
            passSums[i] += milliseconds
            passFrames[i]++
            if (!parts[i].gpu || !parts[i].counted) continue
            gpu += milliseconds
            known = true
        }
        if (known) {
            gpuSum += gpu
            gpuFrames++
        }
        record.add(nowNanos, cpuNanos, handingNanos, if (known) gpu else Double.NaN, resting)
        passTimes.fill(Double.NaN)
    }

    /**
     * Ends the window once it has run its length at [nowNanos], publishing its numbers; [resting] says whether the editor
     * holds its views back in the background this frame. Call once per editor frame.
     */
    fun tick(nowNanos: Long, resting: Boolean = false) {
        if (!started) {
            start(nowNanos)
            return
        }
        this.resting = resting
        if (resting) rested = true
        val elapsed = nowNanos - windowStart
        if (elapsed < windowNanos) return
        // Idle and already shown so: nothing changed, so nothing is published.
        val last = shown
        if (frames == 0 && last != null && last.idle && last.rested == rested) {
            windowStart = nowNanos
            rested = false
            return
        }
        shown = readout(elapsed)
        clear()
        windowStart = nowNanos
    }

    private fun start(nowNanos: Long) {
        started = true
        windowStart = nowNanos
    }

    private fun readout(elapsed: Long): Readout {
        val perFrame = frames.coerceAtLeast(1)
        return Readout(
            framesPerSecond = frames * 1e9 / elapsed,
            frameMilliseconds = if (intervals > 0) intervalSum / 1e6 / intervals else Double.NaN,
            shortestMilliseconds = if (intervals > 0) shortest / 1e6 else Double.NaN,
            longestMilliseconds = if (intervals > 0) longest / 1e6 else Double.NaN,
            cpuMilliseconds = if (frames > 0) cpuSum / 1e6 / frames else Double.NaN,
            gpuMilliseconds = if (gpuFrames > 0) gpuSum / gpuFrames else Double.NaN,
            draws = drawSum / perFrame,
            triangles = triangleSum / perFrame,
            passes = slowestPasses(),
            rested = rested,
            overBudget = overBudget(),
        )
    }

    /** The parts whose average this window was over their budgets, the furthest over first, at most [TOP_PASSES]. */
    private fun overBudget(): List<Over> {
        var over: ArrayList<Over>? = null
        for (i in parts.indices) {
            val budget = budgets[i]
            if (passFrames[i] == 0 || !budget.isFinite() || budget <= 0.0) continue
            val average = passSums[i] / passFrames[i]
            if (average > budget) (over ?: ArrayList<Over>().also { over = it }) += Over(parts[i].name, average, budget)
        }
        return over?.sortedByDescending { it.milliseconds / it.budget }?.take(TOP_PASSES).orEmpty()
    }

    /** The [TOP_PASSES] passes with the most GPU time on average, slowest first, leaving out those that took none. */
    private fun slowestPasses(): List<Pass> {
        val passes = ArrayList<Pass>(TOP_PASSES)
        val taken = BooleanArray(passNames.size)
        repeat(TOP_PASSES) {
            var slowest = -1
            var most = 0.0
            for (i in passNames.indices) {
                if (taken[i] || passFrames[i] == 0 || !parts[i].gpu) continue
                val average = passSums[i] / passFrames[i]
                if (average > most) {
                    most = average
                    slowest = i
                }
            }
            if (slowest < 0) return passes
            taken[slowest] = true
            passes += Pass(passNames[slowest], most)
        }
        return passes
    }

    private fun clear() {
        frames = 0
        intervals = 0
        intervalSum = 0L
        shortest = Long.MAX_VALUE
        longest = 0L
        cpuSum = 0L
        gpuSum = 0.0
        gpuFrames = 0
        drawSum = 0L
        triangleSum = 0L
        rested = false
        passSums.fill(0.0)
        passFrames.fill(0)
    }

    companion object {
        /** How long the numbers are averaged over before they show: half a second, steady enough to read. */
        const val WINDOW_NANOS = 500_000_000L

        /** How many of the slowest passes the stats name. */
        const val TOP_PASSES = 3
    }
}

/** How many times a second the editor draws its views while it rests in the background, as Preferences allow. */
const val BACKGROUND_FRAMES_PER_SECOND = 5

package com.isycat.editormodule

/**
 * A view's last [capacity] presented frames, always kept and cheap to keep, so how frames went on a real machine as
 * the person used it can be read afterwards: the frame rate they saw, its drops, and what each dropped frame was made
 * of. Each frame is the time it presented, the processor's time preparing and recording it, the time handing it to
 * the window took (taking a picture to draw into, submitting, presenting: waits on the GPU and on the window's
 * presentation among them), and the GPU's time for its passes. What the interval between two frames holds beyond
 * these is the editor's own: its interface and everything else its thread did. Its arrays start small and double as
 * frames come until they hold [capacity], a few times in a record's life; a frame otherwise adds to them and makes
 * nothing. A view that never draws keeps a few kilobytes, not the 2 MB of a full record.
 */
class FrameRecord(val capacity: Int = CAPACITY) {
    init {
        require(capacity > 0) { "a record of $capacity frames" }
    }

    private var presentedAt = LongArray(minOf(capacity, FIRST))
    private var cpu = LongArray(presentedAt.size)
    private var handing = LongArray(presentedAt.size)
    private var gpu = FloatArray(presentedAt.size)
    private var rested = BooleanArray(presentedAt.size)
    private var next = 0

    /** Frames recorded since it was made, of which the last [capacity] are kept. */
    var recorded = 0L
        private set

    /**
     * Adds a frame presented at [nowNanos] whose preparing and recording took [cpuNanos] of the processor, whose handing
     * to the window took [handingNanos], with the GPU taking [gpuMilliseconds] for its passes (NaN where not known yet);
     * [resting] where the editor held its views back in the background.
     */
    fun add(nowNanos: Long, cpuNanos: Long, handingNanos: Long, gpuMilliseconds: Double, resting: Boolean) {
        if (next == presentedAt.size) grow()
        presentedAt[next] = nowNanos
        cpu[next] = cpuNanos
        handing[next] = handingNanos
        gpu[next] = gpuMilliseconds.toFloat()
        rested[next] = resting
        next = if (next + 1 == capacity) 0 else next + 1
        recorded++
    }

    // Until it first holds [capacity] frames, the frames fill the arrays from the start with none wrapped: they double.
    private fun grow() {
        val size = minOf(capacity, presentedAt.size * 2)
        presentedAt = presentedAt.copyOf(size)
        cpu = cpu.copyOf(size)
        handing = handing.copyOf(size)
        gpu = gpu.copyOf(size)
        rested = rested.copyOf(size)
    }

    /** A copy of it as it is now, to write elsewhere: a few arrays copied, quick enough for the interface thread. */
    fun copy(): FrameRecord = FrameRecord(capacity).also { copy ->
        copy.presentedAt = presentedAt.copyOf()
        copy.cpu = cpu.copyOf()
        copy.handing = handing.copyOf()
        copy.gpu = gpu.copyOf()
        copy.rested = rested.copyOf()
        copy.next = next
        copy.recorded = recorded
    }

    /**
     * The frames kept, oldest first, as comma-separated values under a line naming them: each one's number, the
     * milliseconds from the first kept to it, since the frame before it, of the processor's preparing and recording,
     * of handing it to the window, of the editor's own between (the interval less those), and of the GPU, and whether
     * the editor rested in the background. Slow for a full record (tens of milliseconds): made from a [copy], elsewhere.
     */
    fun csv(): String {
        val kept = minOf(recorded, capacity.toLong()).toInt()
        val first = if (recorded > capacity) next else 0
        val text = StringBuilder(64 + kept * 48)
        text.append("frame,at ms,interval ms,cpu ms,handing to the window ms,editor between ms,gpu ms,resting\n")
        val start = presentedAt[first]
        var before = 0L
        for (k in 0 until kept) {
            val i = (first + k) % capacity
            val at = presentedAt[i]
            val interval = if (k == 0) Double.NaN else (at - before) / 1e6
            val own = cpu[i] / 1e6
            val hand = handing[i] / 1e6
            text.append(recorded - kept + k + 1).append(',')
            for (value in doubleArrayOf((at - start) / 1e6, interval, own, hand, interval - own - hand, gpu[i].toDouble())) text.thousandths(value).append(',')
            text.append(if (rested[i]) '1' else '0').append('\n')
            before = at
        }
        return text.toString()
    }

    /** When a record was last saved, and how many frames it had recorded then. */
    class Saved {
        var at = 0L
        var frames = 0L
    }

    companion object {
        /** Frames kept: over four minutes at 240 a second, in under 2 MB. */
        const val CAPACITY = 1 shl 16

        /** Frames its arrays first hold: four seconds at 240 a second. */
        private const val FIRST = 1 shl 10
    }
}

/** Appends [value] with three decimals, rounded half up, as Java's "%.3f" writes it; NaN and infinities by name. */
private fun StringBuilder.thousandths(value: Double): StringBuilder {
    if (!value.isFinite()) return append(value.toString())
    val thousandths = kotlin.math.floor(kotlin.math.abs(value) * 1000.0 + 0.5).toLong()
    if (value.toRawBits() < 0L) append('-')
    append(thousandths / 1000).append('.')
    val rest = (thousandths % 1000).toInt()
    if (rest < 100) append('0')
    if (rest < 10) append('0')
    return append(rest)
}

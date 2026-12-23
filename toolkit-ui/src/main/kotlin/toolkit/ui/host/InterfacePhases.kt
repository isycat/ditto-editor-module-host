package toolkit.ui.host

/**
 * Where the interface's frames spend their time, in the three parts of a frame: composing, laying out, and drawing with
 * the handing of the pictures to the windows. Measured only while [measured] is set, which costs four readings of the
 * clock a frame; unset, as it starts, a frame reads none. For a program's own record of its frames
 * (com.isycat.editormodule.FrameRecord), so a slow frame on a person's machine says which part was slow. Set and
 * taken on the interface thread.
 */
object InterfacePhases {
    var measured = false

    private var compose = 0L
    private var layout = 0L
    private var draw = 0L

    /**
     * Puts into [into] the nanoseconds the frames ended since the last take spent composing, laying out and drawing,
     * in that order, and starts counting anew: nothing twice, and nothing lost where two frames ended between takes.
     * Noughts where none ended or none was measured.
     */
    fun take(into: LongArray) {
        into[0] = compose
        into[1] = layout
        into[2] = draw
        compose = 0L
        layout = 0L
        draw = 0L
    }

    /** A frame ended that spent these nanoseconds in its parts. */
    internal fun frame(composeNanos: Long, layoutNanos: Long, drawNanos: Long) {
        compose += composeNanos
        layout += layoutNanos
        draw += drawNanos
    }
}

/**
 * One frame's parts timed by [nanoTime], which is read only where [measured]: [composed], [laid] and [drawn] each end a
 * stretch of one part, which a frame may come to more than once (composed and laid out again where layout wrote state).
 */
internal class PhaseTimes(private val measured: Boolean, private val nanoTime: () -> Long) {
    private var at = if (measured) nanoTime() else 0L
    private var compose = 0L
    private var layout = 0L
    private var draw = 0L

    private fun since(): Long {
        val now = nanoTime()
        return (now - at).also { at = now }
    }

    fun composed() { if (measured) compose += since() }
    fun laid() { if (measured) layout += since() }
    fun drawn() { if (measured) draw += since() }

    /** Hands the frame's parts to [InterfacePhases]; a frame that failed part way hands what it had. */
    fun end() { if (measured) InterfacePhases.frame(compose, layout, draw) }
}

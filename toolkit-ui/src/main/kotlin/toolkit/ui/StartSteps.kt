package toolkit.ui

/**
 * The steps of a program's start inside the toolkit, printed for a timed start (an app's `--timed`) as the app prints
 * its own: `<program> step <step>: <ms since the process started> ms`. Nothing is printed unless [program] is set.
 */
object StartSteps {
    /** The program's name a timed start prints steps under; null, as by default, prints nothing. */
    @Volatile
    var program: String? = null

    /** Prints that [step] has just ended, where the start is timed. */
    fun mark(step: String) {
        val name = program ?: return
        println("$name step $step: ${toolkit.shell.ProcessAge.millis() ?: -1} ms")
    }
}

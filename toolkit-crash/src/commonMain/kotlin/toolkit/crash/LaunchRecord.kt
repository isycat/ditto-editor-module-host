package toolkit.crash

/**
 * What an installed program's single-file launcher (toolkit-single-native) wrote down of a run, in
 * `apps/launches/<name>/<launcher's process>.txt`: read alike by the JVM's gathering and a native program's.
 */
internal class LaunchRecord private constructor(private val lines: List<String>) {
    /** How the run ended, as the system numbers it; null where the launcher ended first, and saw no end. */
    val how: String? = lines.firstOrNull { it.startsWith("exit code") || it.startsWith("ended by") }

    /** What it says, for the run's report, with the end of what the run wrote to its standard error ([errors]), where it kept that. */
    fun describe(errors: String?): String = buildString {
        append("Its launcher's record of it:\n")
        for (line in lines) append("  ").append(line).append('\n')
        if (errors == null) return@buildString
        append("The last it wrote to its standard error (").append(ERRORS).append("):\n")
        for (line in errors.trimEnd().lines().takeLast(LAST_LINES)) append("  ").append(line).append('\n')
    }

    companion object {
        private const val LAST_LINES = 40

        /** The environment variable the launcher names the run's record to the app by. */
        const val VARIABLE = "TOOLKIT_LAUNCH_RECORD"

        /** The record and what the run wrote to its standard error, as its report keeps them. */
        const val FILE = "launcher.txt"
        const val ERRORS = "stderr.txt"

        /** The record [text] of the run of process [pid]; null where it is another launch's, whose launcher was given the same process id. */
        fun of(text: String, pid: Long): LaunchRecord? =
            text.lines().map { it.trimEnd() }.filter { it.isNotEmpty() }.takeIf { "app process: $pid" in it }?.let(::LaunchRecord)

        /** The file beside the record [name] that the launcher kept the run's standard error in. */
        fun errorsBeside(name: String): String = "${name.removeSuffix(".txt")}.stderr.txt"
    }
}

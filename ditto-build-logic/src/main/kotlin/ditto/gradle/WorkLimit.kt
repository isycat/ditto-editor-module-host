package ditto.gradle

import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * How long a program a build runs may take, measured by the work it does, not the time that passes: [cpu] of the
 * processor's time, it and the programs it starts together. A machine busy with other builds slows a program down
 * without making it do more, so only a program that does too much, or [idle] stops doing anything at all (hung),
 * fails; [wall] is the end of waiting however it works. Where the system tells no processor time, as a Mac may
 * not, the longer of [cpu] and [idle] is waited for as time that passes: how much of it was work is not known.
 */
class WorkLimit(
    val cpu: Duration,
    val idle: Duration = Duration.ofMinutes(5),
    val wall: Duration = Duration.ofMinutes(20),
) {
    /** Waits for [process] to end; past the limit it is ended with every program it started, and an error says why [what] failed. */
    fun await(process: Process, what: String) {
        val over = over(
            ended = { process.waitFor(POLL_MILLIS, TimeUnit.MILLISECONDS) },
            used = { used(process.toHandle()) },
            now = System::nanoTime,
        ) ?: return
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        process.waitFor()
        error("$what $over, and was ended")
    }

    /**
     * Waits until [ended], reading the processor time used ([used], null where the system tells none) and the time
     * ([now], in nanoseconds) between; null once it ended within the limit, otherwise what it went over.
     */
    internal fun over(ended: () -> Boolean, used: () -> Duration?, now: () -> Long): String? {
        val started = now()
        var most = Duration.ZERO
        var worked = started
        while (!ended()) {
            val at = now()
            val so = used()
            if (so == null) {
                val clock = maxOf(cpu, idle)
                if (at - started > clock.toNanos()) return "took over ${seconds(clock)} s"
            } else {
                if (so > most) {
                    most = so
                    worked = at
                }
                if (most > cpu) return "used over ${seconds(cpu)} s of processor time"
                if (at - worked > idle.toNanos()) return "did no work for ${seconds(idle)} s"
            }
            if (at - started > wall.toNanos()) return "was still running after ${seconds(wall)} s"
        }
        return null
    }

    private fun seconds(duration: Duration) = duration.toSeconds()

    private companion object {
        const val POLL_MILLIS = 250L

        /** The processor time [process] and every program it started have used, null where the system tells none. */
        fun used(process: ProcessHandle): Duration? {
            val own = process.info().totalCpuDuration().orElse(null) ?: return null
            return process.descendants().toList().fold(own) { sum, child -> sum + child.info().totalCpuDuration().orElse(Duration.ZERO) }
        }
    }
}

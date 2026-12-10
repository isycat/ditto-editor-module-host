package toolkit.shell

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/**
 * How long ago this process started, as the system counts it (so its launcher's and the runtime's own start count
 * too), for start timings. Java's own answer (ProcessHandle's start instant) is exact on Windows and macOS, but on
 * Linux it adds the process's start to the boot time, which the kernel gives in whole seconds: every timing is then off
 * by up to a second, the same for every run since a boot and different after the next (254 ms too long on 12-02). There
 * the kernel's own counts are read instead, both from the boot: the process's start tick (`/proc/self/stat`) and the
 * time since (`/proc/uptime`), each to the hundredth of a second.
 */
object ProcessAge {
    private val linux = System.getProperty("os.name").startsWith("Linux")

    /** The kernel's clock ticks a second as `/proc` gives them (USER_HZ, 100 on every Linux the engine runs on). */
    private const val TICKS = 100.0

    /** Milliseconds since this process started, or null where the system does not say. */
    fun millis(): Long? = millisOf(ProcessHandle.current())

    /** Milliseconds since [process] started, counted as for this one, or null where the system does not say. */
    internal fun millisOf(process: ProcessHandle): Long? = if (linux) fromProc(process.pid()) else
        process.info().startInstant().map { Duration.between(it, Instant.now()).toMillis() }.orElse(null)

    /** When this process started, by this JVM's clock, or null where the system does not say. */
    fun started(): Instant? = millis()?.let { Instant.now().minusMillis(it) }

    private fun fromProc(pid: Long): Long? = try {
        val stat = Files.readString(Path.of("/proc/$pid/stat"))
        // The command's name, in brackets, may hold spaces: the fields are counted from after its closing bracket.
        val fields = stat.substring(stat.lastIndexOf(')') + 2).split(' ')
        val start = fields[19].toLong() / TICKS // field 22 of the line; the first after the name is field 3
        val now = Files.readString(Path.of("/proc/uptime")).substringBefore(' ').toDouble()
        ((now - start) * 1000).toLong()
    } catch (_: Exception) {
        null
    }
}

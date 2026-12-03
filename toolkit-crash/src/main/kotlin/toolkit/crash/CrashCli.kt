package toolkit.crash

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * Crash reports from the command line:
 *
 * ```
 * toolkit-crash gather <folder>               gathers what ended runs left in <folder>, prints every report not
 *                                               yet shown and marks it shown
 * toolkit-crash list <folder>                 prints every report in <folder>, newest first
 * toolkit-crash crash <kind> [--folder <f>]   installs the handler and crashes as <kind> says, to see it reported:
 *                                               null-call, null-write-native-thread, null-call-native-thread, abort
 * ```
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "gather" -> {
            val folder = Path.of(args.getOrNull(1) ?: usage())
            CrashGathering.gather(folder)
            // Every report not shown yet: a later run in the same folder may have gathered it already.
            for (report in CrashReport.list(folder).filter { !it.seen }.reversed()) {
                println(describe(report))
                report.markSeen()
            }
            // What the test agent's watchdog wrote as it stopped a test process (`stopped-<pid>.txt`): why, and every
            // thread's stack. A process it stops ends at once, so this is where the build hears why.
            val stopped = Files.list(folder).use { files -> files.filter { it.fileName.toString().startsWith("stopped-") }.sorted().toList() }
            for (file in stopped) {
                println(Files.readString(file))
                Files.delete(file)
            }
        }
        "list" -> {
            val folder = Path.of(args.getOrNull(1) ?: usage())
            for (report in CrashReport.list(folder)) println("${report.folder}  ${report.summary}")
        }
        "crash" -> {
            val kind = when (args.getOrNull(1)) {
                "null-call" -> CrashKind.NullCall
                "null-write-native-thread" -> CrashKind.NullWriteOnNativeThread
                "null-call-native-thread" -> CrashKind.NullCallOnNativeThread
                "abort" -> CrashKind.Abort
                else -> usage()
            }
            val at = args.indexOf("--folder")
            val folder = if (at >= 0) Path.of(args.getOrNull(at + 1) ?: usage()) else Crashes.defaultFolder("toolkit-crash")
            if (!Crashes.install("toolkit-crash", folder)) {
                System.err.println("toolkit-crash: the native crash handler is not available here")
                exitProcess(1)
            }
            Crashes.context.value("purpose").set("crashing on purpose: ${kind.name}")
            Crashes.crashOnPurpose(kind)
            exitProcess(1)
        }
        else -> usage()
    }
}

/** A new report as a console shows it: where it is, what happened and the crashing thread's first frames. */
fun describe(report: CrashReport): String = buildString {
    append("Crash report: ").append(report.folder).append('\n')
    append("  ").append(report.summary).append('\n')
    val lines = report.text().lines()
    val stack = lines.indexOfFirst { it.startsWith("The thread that crashed") }
    if (stack >= 0) for (line in lines.drop(stack).takeWhile { it.isNotBlank() }.take(16)) append("  ").append(line).append('\n')
    append("  files: ").append(report.files.joinToString(", ") { it.fileName.toString() }).append('\n')
}

private fun usage(): Nothing {
    System.err.println("usage: toolkit-crash gather <folder> | list <folder> | crash <kind> [--folder <folder>]")
    exitProcess(2)
}

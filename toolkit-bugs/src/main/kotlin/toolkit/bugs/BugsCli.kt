package toolkit.bugs

import toolkit.files.Product
import java.nio.file.Path
import java.time.format.DateTimeFormatter

/**
 * `<product> bugs`: the bug reports filed on this machine (F12 in any of its product's programs), listed, shown and triaged,
 * each command a call to [BugReports].
 */
class BugsCli(private val out: (String) -> Unit) {
    fun run(args: List<String>): Int = try {
        val directory = option(args, "--directory")?.let { Path.of(it) }
        val reports = directory?.let(::BugReports) ?: BugReports()
        val rest = without(args, "--directory")
        when (rest.firstOrNull()) {
            null, "list" -> list(reports, rest.drop(1))
            "show" -> show(reports, rest.drop(1))
            "set" -> set(reports, rest.drop(1))
            "directory" -> 0.also { out(reports.root.toString()) }
            "reindex" -> 0.also { reports.reindex(); out("indexed ${reports.list().size} reports in ${reports.root}") }
            else -> usage("unknown bugs command ${rest.first()}")
        }
    } catch (failure: IllegalArgumentException) {
        out("${Product.id} bugs: ${failure.message}")
        1
    }

    private fun list(reports: BugReports, args: List<String>): Int {
        val status = option(args, "--status")?.let(BugStatus::of)
        val app = option(args, "--app")
        val shown = reports.list().filter { (status == null || it.status == status) && (app == null || it.app == app) }
        if (shown.isEmpty()) {
            out("no reports${status?.let { " ${it.id}" }.orEmpty()}${app?.let { " from $it" }.orEmpty()} in ${reports.root}")
            return 0
        }
        val width = shown.maxOf { it.id.length }
        for (report in shown) out("${report.id.padEnd(width)}  ${report.status.id.padEnd(STATUS_WIDTH)}  ${report.title}")
        return 0
    }

    private fun show(reports: BugReports, args: List<String>): Int {
        val id = args.firstOrNull() ?: return usage("show needs a report's id")
        val report = reports.find(id) ?: throw IllegalArgumentException("there is no report $id in ${reports.root}")
        val directory = reports.directory(id)
        out("${report.id}  ${report.status.id}")
        out("filed    ${report.time.format(SHOWN)} from ${report.app} ${report.version}")
        report.project?.let { out("project  $it") }
        out("system   ${report.system}")
        out("picture  ${directory.resolve(BugReports.SCREENSHOT)} (${report.crop.width}x${report.crop.height} at ${report.crop.x},${report.crop.y} of ${report.window.width}x${report.window.height})")
        out("whole    ${directory.resolve(BugReports.FULL)}")
        out("")
        report.description.lines().forEach { out("  $it") }
        out("")
        for (change in report.history) out("${change.time.format(SHOWN)}  ${change.status.id}${change.note?.let { ": $it" }.orEmpty()}")
        return 0
    }

    private fun set(reports: BugReports, args: List<String>): Int {
        val id = args.getOrNull(0) ?: return usage("set needs a report's id")
        val status = args.getOrNull(1)?.let(BugStatus::of) ?: return usage("set needs a status: ${BugStatus.entries.joinToString { it.id }}")
        val changed = reports.setStatus(id, status, option(args, "--note"))
        out("${changed.id} is ${changed.status.id}${changed.history.last().note?.let { ": $it" }.orEmpty()}")
        return 0
    }

    private fun usage(message: String): Int {
        out("${Product.id} bugs: $message\n")
        USAGE.forEach(out)
        return 2
    }

    private fun option(args: List<String>, name: String): String? {
        val at = args.indexOf(name)
        if (at < 0) return null
        return args.getOrNull(at + 1) ?: throw IllegalArgumentException("$name needs a value")
    }

    private fun without(args: List<String>, name: String): List<String> {
        val at = args.indexOf(name)
        return if (at < 0) args else args.take(at) + args.drop(at + 2)
    }

    companion object {
        /** Its lines in its product's help (`moonshine help`), laid out as the command line's own, the product leading each. */
        val USAGE: List<String> get() {
            val bugs = "  ${Product.id} bugs"
            val more = " ".repeat(COLUMN)
            fun command(line: String, about: String? = null) =
                if (about == null) listOf("$bugs $line") else if ("$bugs $line".length < COLUMN) listOf("$bugs $line".padEnd(COLUMN) + about) else listOf("$bugs $line", more + about)
            return command("[list] [--status new|triaged|fixed] [--app <app>] [--directory <dir>]") +
                listOf(
                    "${more}list the bug reports filed with F12 in any ${Product.id} program,",
                    "${more}newest first: id, status and first line; --directory reads",
                    "${more}another machine's reports directory",
                ) +
                command("show <id>", "a report in full: what was written, where, its pictures, history") +
                command("set <id> <status> [--note <text>]") +
                listOf("${more}triage a report: new, triaged or fixed, the note saying why or", "${more}where (a commit)") +
                command("directory", "where this machine keeps its reports")
        }

        /** The column a command's description starts at. */
        private const val COLUMN = 44

        private val STATUS_WIDTH = BugStatus.entries.maxOf { it.id.length }
        private val SHOWN: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    }
}

package toolkit.bugs

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import toolkit.files.AtomicFiles
import toolkit.files.Product
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * Where a program's bug reports come from, as each report records it: the [app] (`editor`, or an app's id), its
 * [version] (the commit it was built from), and what it has open as F12 is pressed ([project]); [name] is what the
 * program is called where the person reads it. The program sets it as it starts. [attachments] are files a report
 * keeps beside its pictures, by name, read as F12 goes down (the editor's last frames' timings, `frames.csv`).
 */
class BugSource(
    val app: String,
    val version: String,
    val name: String = app,
    val attachments: () -> Map<String, ByteArray> = { emptyMap() },
    val project: () -> String? = { null },
)

/**
 * The bug reports kept on this machine, every program's in one folder ([root]), one folder a report:
 *
 * ```
 * bug-reports/
 *   index.json                       every report in a line: id, time, app, status, title; newest first
 *   20261116-192400-123-editor/
 *     report.json                    BugReport: description, app, version, project, crop, status and its history
 *     screenshot.png                 the part of the window the person kept, with the marks they drew
 *     full.png                       the whole window, with the marks
 *     original.png                   the whole window without the marks, where there are any
 *     frames.csv                     what the program attached ([BugSource.attachments]), as the editor its last frames
 * ```
 *
 * A report's folder is written whole beside the others and then moved in, so a listing never sees half of one.
 * `index.json` is made again from the reports' own files each time one is filed or changes, so it never says other
 * than they do. Writes from several programs at once take turns ([locked]).
 */
class BugReports(val root: Path = defaultRoot()) {
    /** Every report, newest first; a folder that does not read as one is left out. */
    fun list(): List<BugReport> {
        if (!root.isDirectory()) return emptyList()
        return root.listDirectoryEntries()
            .filter { it.isDirectory() && !it.name.startsWith(".") }
            .mapNotNull { folder -> runCatching { read(folder) }.getOrNull() }
            .sortedWith(compareByDescending<BugReport> { it.time }.thenByDescending { it.id })
    }

    /** The report [id], or null where there is none. */
    fun find(id: String): BugReport? = folder(id).takeIf { it.isDirectory() }?.let { runCatching { read(it) }.getOrNull() }

    /** Report [id]'s folder. */
    fun folder(id: String): Path {
        require(id.isNotBlank() && id.none { it in "/\\:" } && id != "." && id != "..") { "$id is not a report's id" }
        return root.resolve(id)
    }

    /**
     * Files a report of [description], from [source], at [time]: [full] the whole window's picture as PNG, [window] its
     * size, and [screenshot] the [crop] of it the person kept, as PNG. Where the person drew [marks], both pictures have
     * them drawn in and [original] is the whole window without them, kept as `original.png`. Returns the report as filed.
     */
    fun file(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        time: OffsetDateTime = OffsetDateTime.now(),
        original: ByteArray? = null,
        marks: List<BugMark> = emptyList(),
    ): BugReport = locked {
        require(crop.x + crop.width <= window.width && crop.y + crop.height <= window.height) { "the crop $crop is outside the window $window" }
        val id = freeId(time, source.app)
        val report = BugReport(
            id = id, time = time, app = source.app, version = source.version, project = runCatching(source.project).getOrNull(),
            description = description.trim(), window = window, crop = crop, system = SYSTEM,
            history = listOf(BugReport.Change(BugStatus.NEW, time, null)), marks = marks,
        )
        // A folder half-filed by a program that ended part way, which no one else writes while this holds the lock.
        root.listDirectoryEntries(".filing-*").forEach { it.toFile().deleteRecursively() }
        val filing = root.resolve(".filing-$id")
        Files.createDirectories(filing)
        Files.write(filing.resolve(FULL), full)
        Files.write(filing.resolve(SCREENSHOT), screenshot)
        if (original != null) Files.write(filing.resolve(ORIGINAL), original)
        for ((name, bytes) in runCatching(source.attachments).getOrDefault(emptyMap())) {
            require(name.isNotBlank() && name.none { it in "/\\:" } && !name.startsWith(".") && name !in RESERVED) { "$name is not an attachment's name" }
            Files.write(filing.resolve(name), bytes)
        }
        Files.writeString(filing.resolve(REPORT), BugReport.PRETTY.encodeToString(report.toJson()) + "\n")
        Files.move(filing, folder(id), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        index()
        report
    }

    /** Changes report [id]'s status to [status], [note] saying why or where (a commit); returns it changed. */
    fun setStatus(id: String, status: BugStatus, note: String? = null, time: OffsetDateTime = OffsetDateTime.now()): BugReport = locked {
        val folder = folder(id)
        require(folder.resolve(REPORT).exists()) { "there is no report $id in $root" }
        val changed = read(folder).changed(status, time, note)
        AtomicFiles.write(folder.resolve(REPORT), (BugReport.PRETTY.encodeToString(changed.toJson()) + "\n").toByteArray())
        index()
        changed
    }

    /** Makes `index.json` again from the reports, as filing and changing one do; for a folder changed by hand. */
    fun reindex() = locked { index() }

    private fun index() {
        val reports = list()
        val json = buildJsonObject {
            put("format", BugReport.FORMAT)
            put("reports", buildJsonArray {
                for (report in reports) add(buildJsonObject {
                    put("id", report.id)
                    put("time", report.time.toString())
                    put("app", report.app)
                    put("status", report.status.id)
                    put("title", report.title)
                    put("project", report.project)
                })
            })
        }
        AtomicFiles.write(root.resolve(INDEX), (BugReport.PRETTY.encodeToString(json) + "\n").toByteArray())
    }

    private fun read(folder: Path): BugReport = BugReport.parse(folder.resolve(REPORT).readText())

    private fun freeId(time: OffsetDateTime, app: String): String {
        val base = "${time.format(STAMP)}-${app.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { Product.id }}"
        var id = base
        var n = 2
        while (folder(id).exists() || root.resolve(".filing-$id").exists()) id = "$base-${n++}"
        return id
    }

    /** Runs [work] holding the folder's lock, which every program writing reports takes in turn. */
    private fun <T> locked(work: () -> T): T = synchronized(WRITING) {
        // The system's lock is the process's: threads of one program take turns here first.
        Files.createDirectories(root)
        FileChannel.open(root.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use { work() }
        }
    }

    companion object {
        const val REPORT = "report.json"
        const val SCREENSHOT = "screenshot.png"
        const val FULL = "full.png"

        /** The whole window as it was taken, without the marks the person drew; written only where there are marks. */
        const val ORIGINAL = "original.png"

        /** The names a report's own files take, which no attachment may. */
        private val RESERVED = setOf(REPORT, SCREENSHOT, FULL, ORIGINAL)
        const val INDEX = "index.json"
        private const val LOCK = ".lock"
        private val WRITING = Any()

        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")

        private val SYSTEM: String =
            "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}"

        /**
         * What the reports filed from this program say they came from, set as it starts: a program that sets none files
         * none, and F12 is its own (the standalone IDE's goes to a definition).
         */
        @Volatile
        var source: BugSource? = null

        /**
         * Where this machine's reports are kept: the product's `bugReports.folder` property where set
         * (`moonshine.bugReports.folder`, as tests set it); otherwise `bug-reports` in toolkit.files.Product.home
         * (`~/.moonshine`), the one place the product keeps a person's own files, on every system.
         */
        fun defaultRoot(): Path {
            System.getProperty(FOLDER_PROPERTY)?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }
            return Product.home().resolve("bug-reports")
        }

        /** The property naming the folder reports are kept in, in place of the person's ([defaultRoot]). */
        val FOLDER_PROPERTY: String get() = Product.property("bugReports.folder")
    }
}

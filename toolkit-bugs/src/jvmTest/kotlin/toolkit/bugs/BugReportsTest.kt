package toolkit.bugs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BugReportsTest {
    private val root: Path = Files.createTempDirectory("bug-reports")
    private val reports = BugReports(root)
    private val source = BugSource("plants", "abc1234", "sample plants") { "D:/workspace/plants/birch.plant" }
    private val at = OffsetDateTime.of(2026, 11, 16, 19, 24, 0, 123_000_000, ZoneOffset.UTC)

    private fun file(description: String = "The bark seam shows\nat the second bough", time: OffsetDateTime = at) = reports.file(
        description, source, window = PixelArea(0, 0, 1920, 1080), crop = PixelArea(100, 50, 640, 360),
        full = byteArrayOf(1, 2, 3), screenshot = byteArrayOf(4, 5), time = time,
    )

    @Test
    fun whatTheProgramAttachesIsKeptBesideThePictures() {
        val attaching = BugSource("editor", "abc1234", attachments = { mapOf("frames.csv" to "frame ms\n5.300\n12.700\n".encodeToByteArray()) })
        val report = reports.file("Uneven frames", attaching, window = PixelArea(0, 0, 4, 4), crop = PixelArea(0, 0, 4, 4), full = byteArrayOf(1), screenshot = byteArrayOf(2), time = at)
        assertEquals("frame ms\n5.300\n12.700\n", root.resolve(report.id).resolve("frames.csv").readText())
        val clashing = BugSource("editor", "abc1234", attachments = { mapOf(BugReports.REPORT to byteArrayOf(0)) })
        assertFailsWith<IllegalArgumentException> { reports.file("Clash", clashing, window = PixelArea(0, 0, 4, 4), crop = PixelArea(0, 0, 4, 4), full = byteArrayOf(1), screenshot = byteArrayOf(2), time = at.plusSeconds(1)) }
    }

    @Test
    fun aReportIsADirectoryOfItsJsonAndBothPictures() {
        val report = file()
        assertEquals("20261116-192400-123-plants", report.id)
        val directory = root.resolve(report.id)
        assertContentEquals(byteArrayOf(1, 2, 3), directory.resolve(BugReports.FULL).readBytes())
        assertContentEquals(byteArrayOf(4, 5), directory.resolve(BugReports.SCREENSHOT).readBytes())
        val read = BugReport.parse(directory.resolve(BugReports.REPORT).readText())
        assertEquals(report, read)
        assertEquals("plants", read.app)
        assertEquals("abc1234", read.version)
        assertEquals("D:/workspace/plants/birch.plant", read.project)
        assertEquals(PixelArea(100, 50, 640, 360), read.crop)
        assertEquals(BugStatus.NEW, read.status)
        assertEquals("The bark seam shows", read.title)
        // Nothing half-written is left beside it.
        assertEquals(listOf(".lock", BugReports.INDEX, report.id).sorted(), Files.list(root).map { it.fileName.toString() }.sorted().toList())
    }

    @Test
    fun aMarkedReportKeepsTheOriginalAndListsItsMarks() {
        val marks = listOf(BugMark("ellipse", PixelArea(200, 100, 80, 40)), BugMark("text", PixelArea(300, 160, 120, 24), "this seam"))
        val report = reports.file(
            "Seam", source, window = PixelArea(0, 0, 1920, 1080), crop = PixelArea(100, 50, 640, 360),
            full = byteArrayOf(1), screenshot = byteArrayOf(2), time = at, original = byteArrayOf(3), marks = marks,
            feedback = Feedback(FeedbackType.QUESTION, Vibe.custom("🚀")),
        )
        val directory = root.resolve(report.id)
        assertContentEquals(byteArrayOf(3), directory.resolve(BugReports.ORIGINAL).readBytes())
        val read = BugReport.parse(directory.resolve(BugReports.REPORT).readText())
        assertEquals(marks, read.marks)
        assertEquals(Feedback(FeedbackType.QUESTION, Vibe.custom("🚀")), read.feedback)
        assertEquals(report, read)
        // An unmarked report has no original beside its pictures, and no marks in its JSON.
        val plain = file(time = at.plusSeconds(1))
        assertTrue(!root.resolve(plain.id).resolve(BugReports.ORIGINAL).exists())
        assertTrue("marks" !in root.resolve(plain.id).resolve(BugReports.REPORT).readText())
    }

    @Test
    fun reportsLiveInTheProductsHomeDirectory() {
        val home = Files.createTempDirectory("home")
        val was = System.getProperty("user.home")
        System.setProperty("user.home", home.toString())
        try {
            assertEquals(home.resolve(".toolkit").resolve("bug-reports"), BugReports.defaultRoot())
        } finally {
            System.setProperty("user.home", was)
        }
    }

    @Test
    fun twoReportsTheSameMillisecondEachGetADirectory() {
        val first = file()
        val second = file()
        assertEquals("${first.id}-2", second.id)
        assertEquals(2, reports.list().size)
    }

    @Test
    fun theListIsNewestFirstAndTheIndexSaysWhatTheReportsSay() {
        val older = file("older", at.minusHours(1))
        val newer = file("newer")
        assertEquals(listOf(newer.id, older.id), reports.list().map { it.id })
        reports.setStatus(older.id, BugStatus.FIXED, "fixed in 1a2b3c4", at.plusHours(1))
        val index = Json.parseToJsonElement(root.resolve(BugReports.INDEX).readText()).jsonObject["reports"]!!.jsonArray
        assertEquals(listOf(newer.id, older.id), index.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals(listOf("new", "fixed"), index.map { it.jsonObject["status"]!!.jsonPrimitive.content })
        assertEquals("older", index[1].jsonObject["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun statusChangesKeepTheirHistory() {
        val report = file()
        reports.setStatus(report.id, BugStatus.TRIAGED, "  plant editor thread  ", at.plusMinutes(5))
        val fixed = reports.setStatus(report.id, BugStatus.FIXED, null, at.plusMinutes(9))
        assertEquals(BugStatus.FIXED, reports.find(report.id)!!.status)
        assertEquals(listOf(BugStatus.NEW, BugStatus.TRIAGED, BugStatus.FIXED), fixed.history.map { it.status })
        assertEquals("plant editor thread", fixed.history[1].note)
        assertNull(fixed.history[2].note)
    }

    @Test
    fun aDirectoryThatIsNotAReportIsLeftOut() {
        file()
        Files.createDirectories(root.resolve("not-a-report"))
        Files.writeString(Files.createDirectories(root.resolve("broken")).resolve(BugReports.REPORT), "{")
        assertEquals(1, reports.list().size)
    }

    @Test
    fun badRequestsSayWhy() {
        assertFailsWith<IllegalArgumentException> { reports.setStatus("nothing", BugStatus.FIXED) }
        assertFailsWith<IllegalArgumentException> { reports.directory("../elsewhere") }
        assertFailsWith<IllegalArgumentException> { BugStatus.of("done") }
        assertFailsWith<IllegalArgumentException> {
            reports.file("x", source, PixelArea(0, 0, 100, 100), PixelArea(50, 50, 60, 10), byteArrayOf(), byteArrayOf())
        }
    }

    @Test
    fun theCommandLineListsShowsAndTriages() {
        val report = file()
        fun run(vararg args: String): Pair<Int, String> {
            val out = StringBuilder()
            val code = BugsCli { out.appendLine(it) }.run(listOf("--directory", root.toString()) + args)
            return code to out.toString()
        }
        val (listed, list) = run("list")
        assertEquals(0, listed)
        assertTrue(report.id in list && "new" in list && "The bark seam shows" in list, list)
        assertEquals(0, run("set", report.id, "triaged", "--note", "plants thread").first)
        assertTrue(report.id in run("list", "--status", "triaged").second)
        assertTrue("no reports new" in run("list", "--status", "new").second)
        val (_, shown) = run("show", report.id)
        assertTrue("at the second bough" in shown && "triaged: plants thread" in shown && "640x360 at 100,50 of 1920x1080" in shown, shown)
        assertEquals(1, run("set", report.id, "done").first)
        assertEquals(2, run("explode").first)
        assertTrue(root.resolve(report.id).exists())
    }
}

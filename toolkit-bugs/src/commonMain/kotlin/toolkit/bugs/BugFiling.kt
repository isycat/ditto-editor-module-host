package toolkit.bugs

/** A part of an image, in its pixels. */
data class PixelArea(val x: Int, val y: Int, val width: Int, val height: Int) {
    init {
        require(x >= 0 && y >= 0 && width > 0 && height > 0) { "the area $x,$y ${width}x$height is empty or outside" }
    }
}

/**
 * A mark the person drew on the picture before filing: its [kind] ("ellipse", "arrow", "text"…), the [area] it covers
 * in `full.png`'s pixels, and the words of a text mark ([text]). Listed in `report.json` so a reader finds what was
 * pointed at without looking.
 */
data class BugMark(val kind: String, val area: PixelArea, val text: String? = null)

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
 * Where the F12 card files a report locally: the desktop's [BugReports] on this machine, or a test's. It writes the
 * report whole and says where it is kept, as the person reads it (a directory's path), which the card's note shows.
 */
fun interface BugFiler {
    fun file(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
    ): String
}

/**
 * Where the F12 card submits a report online (such as dittoSPACE): stages the report and opens it in the person's
 * default browser for review and submission. Returns the URL opened.
 */
fun interface BugSubmitter {
    fun submit(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
    ): String
}

/**
 * Shared bug-report source registration across JVM and native desktop programs.
 * Set once as the program starts (or automatically by the host frame from the program descriptor).
 */
object BugFiling {
    /** Where reports filed from this program say they came from; null disables F12. */
    var source: BugSource?
        get() = bugFilingSource()
        set(value) = setBugFilingSource(value)
}

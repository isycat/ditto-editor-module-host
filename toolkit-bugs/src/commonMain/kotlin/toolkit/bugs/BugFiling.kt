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

/** What a person's feedback is, which they say before it is sent: [label] as they read it, [id] as a report says it. */
enum class FeedbackType(val id: String, val label: String) {
    BUG("bug", "Bug"),
    FEATURE("feature", "Feature request"),
    QUESTION("question", "Question"),
    GENERAL("general", "General");

    companion object {
        /** The type a report says, or null where this program does not know it. */
        fun of(id: String): FeedbackType? = entries.firstOrNull { it.id == id }
    }
}

/**
 * How a person feels about it, as an [emoji]: one of [FACES] or [CONFUSED], each with a [label] to read, or an emoji of
 * their own ([custom]). A report says it as [id], a custom one as the emoji itself.
 */
class Vibe private constructor(val id: String, val emoji: String, val label: String) {
    override fun equals(other: Any?) = other is Vibe && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = id

    companion object {
        /** From very unhappy to very happy. */
        val FACES: List<Vibe> = listOf(
            Vibe("very_unhappy", "\uD83D\uDE1E", "Very unhappy"),
            Vibe("unhappy", "\uD83D\uDE41", "Unhappy"),
            Vibe("neutral", "\uD83D\uDE10", "Neither happy nor unhappy"),
            Vibe("happy", "\uD83D\uDE42", "Happy"),
            Vibe("very_happy", "\uD83D\uDE04", "Very happy"),
        )

        val CONFUSED: Vibe = Vibe("confused", "\uD83E\uDD14", "Confused")

        /** An [emoji] of the person's own: exactly one, with nothing round it. */
        fun custom(emoji: String): Vibe = Vibe(emoji, emoji, emoji)

        /** The vibe a report says: a face's id, or the emoji itself. */
        fun of(id: String): Vibe = (FACES + CONFUSED).firstOrNull { it.id == id } ?: custom(id)
    }
}

/** What a person chose beside their words: the [type] of feedback, and their [vibe] where they gave one. */
data class Feedback(val type: FeedbackType, val vibe: Vibe? = null)

/**
 * Where a program's bug reports come from, as each report records it: the [app] (`editor`, or an app's id), its
 * [version] (the commit it was built from), and what it has open as F12 is pressed ([project]); [name] is what the
 * program is called where the person reads it. The program sets it as it starts. [attachments] are files a report
 * keeps beside its pictures, by name, read as F12 goes down (the editor's last frames' timings, `frames.csv`).
 * [reportsTo] is the dittoSPACE project its reports go to, by its id, key or name, where that is not the [app]'s own.
 * [document] is what the person works on, asked as F12 goes down: where there is one, the card offers to send it too, and
 * it goes only where the person says so.
 */
class BugSource(
    val app: String,
    val version: String,
    val name: String = app,
    val attachments: () -> Map<String, ByteArray> = { emptyMap() },
    val reportsTo: String = app,
    val document: () -> FeedbackDocument? = { null },
    val project: () -> String? = { null },
) {
    @Deprecated("Kept for programs built against 0.48.0", level = DeprecationLevel.HIDDEN)
    constructor(
        app: String,
        version: String,
        name: String = app,
        attachments: () -> Map<String, ByteArray> = { emptyMap() },
        reportsTo: String = app,
        project: () -> String? = { null },
    ) : this(app, version, name, attachments, reportsTo, { null }, project)
}

/** The document a person may send with their feedback, as it stands when they send it, unsaved work included. */
fun interface FeedbackDocument {
    /**
     * Takes its content, on the interface's thread. What comes back gives its files, by name, off that thread, and throws
     * saying why where it can't.
     */
    fun take(): suspend () -> Map<String, ByteArray>
}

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
        feedback: Feedback,
    ): String
}

/** A file the person attached to their feedback: its [size] in bytes is known before [read] is asked for them. */
class FeedbackFile(val name: String, val size: Long, val read: () -> ByteArray)

/** The most a server takes: [fileBytes] of one file, and [reportBytes] and [files] of one report, its picture included. Null where it says none. */
class FeedbackLimits(val fileBytes: Long?, val reportBytes: Long?, val files: Int?)

/** Which of the [FeedbackLimits] a file is over. */
enum class FeedbackLimit { FILE, REPORT, FILES }

/** A file that was not sent: over a [limit] of the server's, or for another reason, which [why] says. */
class UnsentFile(val name: String, val limit: FeedbackLimit?, val why: String? = null)

/**
 * Feedback open in the person's browser at [url], without the [unsent] files; the [limits] are those the server named.
 * Where it is not [opened], the browser let no new tab open, and the person opens [url] by a press of their own.
 */
class SubmittedFeedback(val url: String, val unsent: List<UnsentFile> = emptyList(), val limits: FeedbackLimits? = null, val opened: Boolean = true) {
    @Deprecated("Kept for programs built against 0.68.0", level = DeprecationLevel.HIDDEN)
    constructor(url: String, unsent: List<UnsentFile> = emptyList(), limits: FeedbackLimits? = null) : this(url, unsent, limits, true)
}

/**
 * Where the F12 card submits a report online (such as dittoSPACE): stages the report and opens it in the person's
 * default browser for review and submission. Returns the URL opened.
 */
fun interface BugSubmitter {
    /**
     * Submits as the other [submit] does, with the [files] the person attached. One that can't be sent is named in what
     * comes back, and the rest still goes; a submitter that has this from here sends none of them.
     */
    fun submit(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
        feedback: Feedback,
        files: List<FeedbackFile>,
    ): SubmittedFeedback = SubmittedFeedback(
        submit(description, source, window, crop, full, screenshot, original, marks, feedback),
        files.map { UnsentFile(it.name, null, "files can't be sent there") },
    )

    fun submit(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
        feedback: Feedback,
    ): String

    /**
     * The person pressed Submit, and [send] comes next, once the pictures are made: a page opens its new tab now, as the
     * browser lets it only then. On the interface's thread.
     */
    fun pressed() {}

    /** What [pressed] announced never came to [send], as a file could not be read: a page takes its empty tab away. */
    fun dropped() {}

    /** Submits as [submit] does, without holding the thread where the system's web answers later, as in a page. What the card calls. */
    suspend fun send(
        description: String,
        source: BugSource,
        window: PixelArea,
        crop: PixelArea,
        full: ByteArray,
        screenshot: ByteArray,
        original: ByteArray?,
        marks: List<BugMark>,
        feedback: Feedback,
        files: List<FeedbackFile>,
    ): SubmittedFeedback = submit(description, source, window, crop, full, screenshot, original, marks, feedback, files)
}

/**
 * A crash a program's earlier run left, as it is sent: [summary] in a line, the [time] it ended as the person reads it,
 * and its report's [files], text by name, the report itself first.
 */
class CrashFiling(val summary: String, val time: String, val files: Map<String, String>)

/**
 * Where the crash notice submits a crash online (such as dittoSPACE): stages it and opens it in the person's default
 * browser, where they look it over and submit it, as [BugSubmitter] does a bug report. Returns the URL opened.
 */
fun interface CrashSubmitter {
    fun submit(crash: CrashFiling, source: BugSource): String
}

/**
 * Shared bug-report source registration across JVM and native desktop programs.
 * Set once as the program starts (or automatically by the host frame from the program descriptor).
 */
object BugFiling {
    /** Where reports filed from this program say they came from; null files none: no key opens the card, and the menu has no entry for it. */
    var source: BugSource?
        get() = bugFilingSource()
        set(value) = setBugFilingSource(value)

    /**
     * Keeps the reports this program saves, where it has a place and a form of its own for them, such as a directory the
     * person chose or numbered reports. It has all the report is of: the program's own [BugSource.attachments], as they
     * were when F12 went down, and the document where the person ticked it. Called away from the interface's thread, for
     * one report at a time or several. Null keeps them where every program's are ([defaultBugFiler]).
     */
    @kotlin.concurrent.Volatile
    var filer: BugFiler? = null
}

package toolkit.ui

import com.isycat.compose.ditto.BugReport
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Attached
import com.isycat.compose.ditto.fileSize
import com.isycat.compose.ditto.AreaFrame
import com.isycat.compose.ditto.Keycaps
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.titleBarHeight
import com.isycat.compose.ditto.TextMenuPopup
import com.isycat.compose.ditto.rememberTextMenu
import com.isycat.compose.ditto.textMenu
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.bugs.FeedbackType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyRecording
import toolkit.appshell.keys.code
import toolkit.text.loc
import toolkit.ui.spell.SpellChecking
import toolkit.ui.spell.SpellChecker
import toolkit.ui.spell.squiggle
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.bugs.BugFiler
import toolkit.bugs.BugSource
import toolkit.bugs.BugSubmitter
import toolkit.bugs.Feedback
import toolkit.bugs.FeedbackFile
import toolkit.bugs.FeedbackLimit
import toolkit.bugs.FeedbackLimits
import toolkit.bugs.PixelArea
import toolkit.bugs.SubmittedFeedback
import toolkit.bugs.UnsentFile
import toolkit.bugs.defaultBugFiler
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The key that opens the feedback card where a program gives it none of its own: F12, and in a page F8, as F12 is the
 * browser's there, whose tools it opens. What a program's own command for it has by default, so that its menu says the
 * key the window hears.
 */
val feedbackKey: KeyChord = KeyChord(feedbackKeyCode)

internal expect val feedbackKeyCode: Int

/** Whether feedback can be kept on this computer rather than sent: not in a page, which has nowhere to. */
private val keepsFeedback: Boolean by lazy { defaultBugFiler() != null }

/** What the design's button that keeps feedback says; in a page there is that one alone, and it sends. */
internal val keepingFeedback: String get() = if (keepsFeedback) "Save feedback".loc else "Submit feedback".loc

/**
 * The feedback of the window this is composed in, for a program that opens its card from a menu, a key or a notice of its
 * own as [feedbackKey] does ([BugReporter.start]). A program that lets the person choose another key says that it owns
 * [feedbackKey] then, so that it no longer opens the card. Null in a window that has none.
 */
val LocalBugReporter = staticCompositionLocalOf<BugReporter?> { null }

/**
 * F12 in a window ([feedbackKey]): a person's feedback, a bug or anything else. The window's picture is taken from its own surface as F12 goes down ([capture]),
 * before anything changes on it; a card over the window then asks what they have to say and what it is ([Feedback]), and lets the picture be cropped, and
 * Enter files it ([filer]) while Escape puts it away. Encoding the pictures and writing the report happen off the
 * interface's thread, so the window never waits on them; a notice says it was filed.
 */
@Stable
class BugReporter(
    /** Where its work runs: the window's interface thread, the pictures encoded and reports written away from it. */
    private val scope: CoroutineScope,
    /** The window's next frame as its own pixels, BGRA and immutable. */
    private val capture: suspend () -> org.jetbrains.skia.Bitmap,
    /** Where reports are filed: this machine's directory on the desktop (`BugReports().filer`), or a test's. */
    private val filer: () -> BugFiler,
    /** Where reports come from now, as the program set it as it started, or null where it files none: F12 is then not taken. */
    private val source: () -> BugSource?,
    /** Shows where a filed report is kept, as [BugFiler] named it, in the system's file manager; null where there is none. */
    internal val reveal: ((String) -> Unit)? = null,
    /** The system's spell checker, looked for as the card first shows where none was chosen ([SpellChecking.useFirst]). */
    private val spelling: () -> SpellChecker? = { null },
    /** Sends a report online (such as dittoSPACE via the default browser); null where online submission is disabled. */
    private val submitter: (() -> BugSubmitter)? = null,
) {
    /** The markup's tool, colour and width, kept from one report of the window to the next. */
    val style = MarkupStyle()

    /** The report being written, while its card shows. */
    var draft: BugDraft? by mutableStateOf(null)
        private set

    /** What the notice under the title bar says: a report filed, or why it could not be. */
    var note: BugNote? by mutableStateOf(null)
        internal set

    private var capturing = false

    /** Whether its window has gone: a picture that arrives after is let go of at once. */
    private var closed = false

    /** Its window has gone: the card goes, and nothing opens again. On the interface's thread. */
    fun close() {
        closed = true
        for (open in returned) open.release()
        returned.clear()
        cancel()
    }

    private val held = HeldKeys()

    /** Reports that could not be sent or saved while another was being written: each shows again once that one is put away. */
    private val returned = ArrayDeque<BugDraft>()

    /** The most the server took when feedback was last submitted here, which the card marks a larger file by; null before. */
    internal var limits: FeedbackLimits? by mutableStateOf(null)
        private set

    /** Whether the keys pressed in the window are the card's now: it shows, or is on its way ([holds]). */
    val takesKeys: Boolean get() = draft != null || held.holding

    /**
     * Takes [event] while the card is on its way, from F12 (or [start]) until its field has the keyboard: what is typed
     * then is written in it as it shows, rather than lost, or the program's. True where it took it. A window asks this
     * of each key before anything of its program's, also of a key the program has its own use for; [key] asks it too.
     */
    fun holds(event: KeyEvent): Boolean = held.take(event)

    /**
     * [open]'s field has the keyboard, and shows its words as they stand: what was held is written after them, a key of
     * the card's own ([keys]) doing what it does. Once nothing is left, the keys are the field's.
     */
    internal fun writeHeld(open: BugDraft, keys: (KeyEvent) -> Boolean) {
        if (!held.holding) return
        val before = open.description
        for (event in held.taken()) {
            if (!keys(event)) open.description = writtenAfter(open.description, event)
            if (draft !== open) return held.end()
        }
        // Written over by the next key where the field does not show the words yet: the field asks again once it does.
        if (open.description == before) held.end()
    }

    /**
     * Takes [feedbackKey] (down, up and typed) where it is the key, with no modifier held; a report starts as it goes down. True
     * where it took the key. A window whose program has its own use for the key asks this only where it has none now, and
     * a keys page recording keys ([KeyRecording]) has it as any other.
     */
    fun key(event: KeyEvent): Boolean {
        if (holds(event)) return true
        if (event.key.code != feedbackKey.key || source() == null || KeyRecording.active) return false
        if (event.isCtrlPressed || event.isShiftPressed || event.isAltPressed || event.isMetaPressed) return false
        if (event.type == KeyEventType.KeyDown) start()
        return true
    }

    /** Takes the window's picture and opens the card, unless one is open or being opened. On the interface's thread. */
    fun start() {
        if (draft != null || capturing || closed) return
        // What was open as F12 went down, and what the program attaches, read now rather than as the report is written.
        val source = source()?.let { from ->
            val open = runCatching(from.project).getOrNull()
            val attached = runCatching(from.attachments).getOrDefault(emptyMap())
            val document = runCatching(from.document).getOrNull()
            BugSource(from.app, from.version, from.name, attachments = { attached }, reportsTo = from.reportsTo, document = { document }, project = { open })
        } ?: return
        capturing = true
        held.start()
        scope.launch {
            val picture = try {
                capture()
            } catch (failure: CancellationException) {
                capturing = false
                held.end()
                throw failure
            } catch (failure: Exception) {
                // What goes wrong may be the drawing itself: the person still says what they have to, without a picture.
                val why = (failure.cause ?: failure).message ?: "nothing was drawn".loc
                capturing = false
                if (closed) held.end() else draft = BugDraft(noPicture(), source, scope, spelling, why)
                return@launch
            }
            capturing = false
            if (closed) picture.close() else draft = BugDraft(picture, source, scope, spelling)
        }
    }

    /** Puts the card away, filing nothing. */
    fun cancel() {
        draft?.release()
        draft = returned.removeFirstOrNull()
        held.end()
    }

    /** Whether online submission (such as dittoSPACE via the default browser) is available. */
    internal val canSubmit: Boolean get() = submitter != null

    /**
     * Saves [open] locally as it stands: the card goes at once, and the report is written on a thread of its own,
     * the note saying where it was saved once it is.
     */
    fun file(open: BugDraft) {
        sendDraft(open, submitOnline = false)
    }

    /**
     * Submits [open] online (via [submitter]) and opens it in the system's default browser: the card goes at once,
     * and the report is staged with its files and opened on a thread of its own. Where that fails, the card is back with
     * all that was written.
     */
    fun submit(open: BugDraft) {
        if (submitter == null) return
        sendDraft(open, submitOnline = true)
    }

    private fun sendDraft(open: BugDraft, submitOnline: Boolean) {
        if (open.description.isBlank() || draft !== open) return
        val feedback = Feedback(open.type ?: return open.askType(), open.vibe)
        open.markup.finishText()
        // Held for the sending now, until it is done or the card is back.
        draft = returned.removeFirstOrNull()
        held.end()
        // Submitted, the person's own files go by themselves, read once the server has said how large they may be.
        val (own, files) = open.files.partition { submitOnline && it.picked }
        val source = open.source.let { from ->
            BugSource(from.app, from.version, from.name, attachments = { files.associate { it.name to it.read() } }, reportsTo = from.reportsTo, project = from.project)
        }
        // The document as it stands now, where the person ticked it; a failure is said as any other of the sending.
        val document = runCatching { if (open.sendsDocument) open.source.document()?.take() else null }
        val description = open.description
        val crop = open.crop ?: IntRect(0, 0, open.picture.width, open.picture.height)
        val marks = open.markup.marks
        // Drawn here, as the card drew them; encoded and written away from the interface's thread.
        val marked = open.drawing?.takeIf { marks.isNotEmpty() }?.flatten(marks)
        // What was pixelated or redacted stays hidden in the original too: it has those marks alone drawn in.
        val hiding = marks.filter { it.kind == MarkKind.PIXELATE || it.kind == MarkKind.REDACT }
        val original = if (marked == null || hiding.isEmpty()) null else open.drawing?.flatten(hiding)
        val noted = marks.map { it.note(open.picture.width, open.picture.height) }
        if (submitOnline) {
            note = BugNote(true, if (own.isEmpty() && !open.sendsDocument) "Opening your feedback in the browser…".loc else "Sending your feedback and its files…".loc, busy = true)
        }
        // Told of the press now, while the browser still lets a page open a tab for it.
        val sender = if (submitOnline) checkNotNull(submitter)() else null
        sender?.pressed()
        scope.launch {
            // Written to its end even where the window closes or the program quits meanwhile ([filing]).
            val result = filing {
                runCatching {
                    // One that can't be read is said, rather than left out in silence.
                    val attached = source.attachments()
                    val documents = LinkedHashMap<String, ByteArray>()
                    for ((name, content) in document.getOrThrow()?.invoke().orEmpty()) {
                        documents[freeName(name, attached.keys + own.map { it.name } + documents.keys)] = content
                    }
                    // Submitted, it goes as the person's own files do; saved, beside the pictures.
                    val bytes = if (submitOnline) attached else attached + documents
                    val source = BugSource(source.app, source.version, source.name, attachments = { bytes }, reportsTo = source.reportsTo, project = source.project)
                    val shown = marked ?: open.picture
                    val full = png(shown)
                    val part = org.jetbrains.skia.Bitmap()
                    try {
                        check(shown.extractSubset(part, org.jetbrains.skia.IRect.makeLTRB(crop.left, crop.top, crop.right, crop.bottom))) { "the crop is outside the picture" }
                        val windowArea = PixelArea(0, 0, open.picture.width, open.picture.height)
                        val cropArea = PixelArea(crop.left, crop.top, crop.width, crop.height)
                        val shotPng = png(part)
                        val originalPng = marked?.let { png(original ?: open.picture) }
                        if (sender != null) {
                            val sent = sender.send(
                                description, source, windowArea, cropArea, full, shotPng, originalPng, noted, feedback,
                                own.map { FeedbackFile(it.name, it.size, it.read) } + documents.map { (name, content) -> FeedbackFile(name, content.size.toLong()) { content } },
                            )
                            val said = if (!sent.opened) "Your feedback is ready to look over and send".loc else if (sent.unsent.isEmpty()) "Your feedback is open in the browser".loc else "Your feedback is open in the browser, but not every file was sent".loc
                            BugNote(true, said).also { it.sent = sent }
                        } else {
                            val directory = filer().file(
                                description, source, windowArea, cropArea, full, shotPng, originalPng, noted, feedback,
                            )
                            BugNote(true, "Feedback saved in {directory}".loc("directory" to directory), directory)
                        }
                    } finally {
                        part.close()
                    }
                }
            }
            marked?.close()
            original?.close()
            note = result.fold(
                {
                    open.release()
                    it.sent?.limits?.let { named -> limits = named }
                    it
                },
                {
                    sender?.dropped()
                    bringBack(open)
                    val why = "why" to it.message
                    BugNote(false, if (submitOnline) "The feedback could not be submitted: {why}".loc(why) else "The feedback could not be saved: {why}".loc(why))
                },
            )
        }
    }

    /** Shows [open] again, which could not be sent or saved, with all that was written: now, or once the card is free. */
    private fun bringBack(open: BugDraft) {
        when {
            closed -> open.release()
            draft == null -> draft = open
            else -> returned += open
        }
    }

    private fun png(bitmap: org.jetbrains.skia.Bitmap): ByteArray {
        val image = org.jetbrains.skia.Image.makeFromBitmap(bitmap)
        try {
            return checkNotNull(image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)) { "the picture could not be encoded" }.bytes
        } finally {
            image.close()
        }
    }
}

/**
 * A report being written: the window's [picture], where it came from ([source], with what was open as F12 went down),
 * the part of the picture kept ([crop], all of it where null) and what it says.
 */
@Stable
class BugDraft internal constructor(
    internal val picture: org.jetbrains.skia.Bitmap,
    internal val source: BugSource,
    private val scope: CoroutineScope,
    /** The system's spell checker, looked for as the card first shows ([BugReporter]). */
    internal val spelling: () -> SpellChecker?,
    /** Why the window's picture could not be taken, [picture] then a single empty pixel; null where it was. */
    internal val pictureless: String? = null,
) {
    /** The picture as the card draws it, sharing its pixels. */
    val image: ImageBitmap = picture.asComposeImageBitmap()

    /** The marks drawn on the picture and the part of it kept, with their undo history. */
    val markup = Markup(picture.width, picture.height)

    /** The part of the picture kept, all of it where null; setting it is one undo step of [markup]. */
    var crop: IntRect?
        get() = markup.crop
        set(value) = markup.cropTo(value)

    /** What the card's own parts choose and show: its words and its kind. */
    internal val card = com.isycat.compose.ditto.Feedback()

    var description: String by card::words

    /** What it is, which the person says before it is sent; null until then. */
    var type: FeedbackType?
        get() = card.kind?.let(FeedbackType.entries::get)
        set(value) {
            card.kind = value?.ordinal
        }

    /** How they feel about it, where they say so. */
    var vibe: toolkit.bugs.Vibe? by mutableStateOf(null)

    /** What goes with it: what the program attached, then what the person did ([attach]), each until it is taken off. */
    var files: List<BugFile> by mutableStateOf(runCatching(source.attachments).getOrDefault(emptyMap()).map { (name, bytes) -> BugFile(name, bytes.size.toLong(), picked = false) { bytes } })

    init {
        // Who reads the report is told why it has none.
        if (pictureless != null) "The window's picture could not be taken: $pictureless\n".encodeToByteArray().let { why ->
            files += BugFile(freeName(NO_PICTURE, files.map { it.name }), why.size.toLong(), picked = false) { why }
        }
    }

    /** Attaches [more], each under a name of its own that a report can keep it by. */
    fun attach(more: List<BugFile>) {
        for (file in more) files += BugFile(freeName(file.name, files.map { it.name }), file.size, true, file.read)
    }

    /** Whether the program has a document open that the person may send with it ([BugSource.document]). */
    internal val offersDocument: Boolean = source.document() != null

    /** Whether that document goes with it: only where the person ticked it. */
    internal val sendsDocument: Boolean get() = offersDocument && card.document

    /** Has the card ask for the [type], which is missing. */
    internal fun askType() = card.send {}

    /** How the card draws the marks, made as it first shows (it lays text out as the window does); null until then. */
    internal var drawing: MarkupDrawing? = null

    private var pixelating = false

    /** Makes the pixelated picture on a thread of its own, once, holding the picture until it is made. */
    internal fun pixelate() {
        val drawing = drawing ?: return
        if (pixelating) return
        pixelating = true
        hold()
        scope.launch {
            try {
                withContext(Dispatchers.Default) { drawing.makePixelated() }
            } finally {
                release()
            }
        }
    }

    /** Who still uses [picture]: the reporter until the report is filed or put away, and the card while it shows. Closed at none. */
    private var holders = 1

    internal fun hold() {
        holders++
    }

    /** Lets go of the picture; the last to let go closes it. On the interface's thread. */
    internal fun release() {
        if (--holders > 0) return
        drawing?.close()
        picture.close()
    }
}

/** [name] as a report can keep a file by, with a number where one of [taken], or a file of the report's own, has it. */
private fun freeName(name: String, taken: Collection<String>): String {
    val plain = name.replace(Regex("[/\\\\:]"), "_").trimStart('.').ifBlank { "file" }
    val dot = plain.lastIndexOf('.').takeIf { it > 0 } ?: plain.length
    return generateSequence(1) { it + 1 }.map { if (it == 1) plain else plain.substring(0, dot) + " $it" + plain.substring(dot) }
        .first { free -> taken.none { it.equals(free, ignoreCase = true) } && free.lowercase() !in REPORTS_OWN }
}

/** A file that goes with feedback: one the person [picked], or one the program attached. [read] is asked for its bytes as the report is written. */
class BugFile(val name: String, val size: Long, internal val picked: Boolean = true, internal val read: () -> ByteArray)

/** Asks the person for files to attach to feedback in this window, none where they choose none; null where a window can't ask. */
val LocalFilesToAttach = staticCompositionLocalOf<(suspend () -> List<BugFile>)?> { null }

/** What the notice of a report says: whether a report was [filed], in [directory] as its filer named it, [text] in a line. */
@Stable
class BugNote(val filed: Boolean, val text: String, val directory: String? = null, /** Whether it is still under way. */ internal val busy: Boolean = false) {
    /** What was submitted, where it was. */
    internal var sent: SubmittedFeedback? = null

    /** Where the feedback is to be looked over, while the browser let no tab open for it. */
    internal val unopened: String? get() = sent?.takeIf { !it.opened }?.url

    /** The files that were not sent, and why. */
    internal val unsent: List<UnsentFile> get() = sent?.unsent.orEmpty()
}

/** Which files were not sent, a line for each reason; a limit is named with what it is. */
private fun unsentSaid(sent: SubmittedFeedback): String = sent.unsent.groupBy { it.limit to if (it.limit == null) it.why else null }.entries.joinToString("\n") { (reason, files) ->
    val names = files.take(NAMES_SAID).joinToString(", ") { it.name }
    val named = if (files.size > NAMES_SAID) "{files} and {count} more".loc("files" to names, "count" to files.size - NAMES_SAID) else names
    val (limit, why) = reason
    val most = when (limit) {
        FeedbackLimit.FILE -> sent.limits?.fileBytes?.let { "over {size}, the most for one file".loc("size" to limitSize(it)) }
        FeedbackLimit.REPORT -> sent.limits?.reportBytes?.let { "over {size}, the most for all files together".loc("size" to limitSize(it)) }
        FeedbackLimit.FILES -> sent.limits?.files?.let { "over {count} files, the most with the picture".loc("count" to it) }
        null -> why?.loc
    }
    "$named: ${most ?: "too big to send".loc}"
}

/** A server's limit as it states it, in whole binary megabytes; another number as any size. */
private fun limitSize(bytes: Long): String = if (bytes > 0 && bytes % MEGABYTE == 0L) "${bytes / MEGABYTE} MB" else fileSize(bytes)

private const val MEGABYTE = 1024L * 1024L

/** How many files a reason names before it counts them. */
private const val NAMES_SAID = 3

/**
 * The feedback card over the window [reporter] reports from, while one is being written, and the note that one was
 * filed. The window composes it over its content.
 */
@Composable
fun BugReportLayer(reporter: BugReporter) {
    DisposableEffect(reporter) { onDispose(reporter::close) }
    reporter.draft?.let { draft ->
        BugReportCard(
            reporter, draft, reporter.style, draft.source.name,
            onFile = { reporter.file(draft) },
            onSubmit = if (reporter.canSubmit) ({ reporter.submit(draft) }) else null,
            onCancel = reporter::cancel,
        )
    }
    reporter.note?.let { note ->
        LaunchedEffect(note) {
            // Under way, it stays until what comes of it is said.
            // Files left behind are said until that is closed: the browser stands in front by now.
            // Not opened, it waits for the person to open it.
            if (note.busy || note.unsent.isNotEmpty() || note.unopened != null) return@LaunchedEffect
            kotlinx.coroutines.delay(if (note.filed) NOTE_MILLIS else NOTE_MILLIS * 2)
            if (reporter.note === note) reporter.note = null
        }
        // A popup of its own for each: why feedback could not be sent stands over the card that is back with it.
        androidx.compose.runtime.key(note) { NotePopup(clearOfNotices = reporter.draft == null) {
            val reveal = reporter.reveal
            val directory = note.directory
            val left = note.unsent.isNotEmpty()
            val browser = LocalUriHandler.current
            val open = note.unopened?.let { url -> NoticeAction("Open".loc(context = "what opens the feedback in the browser"), ButtonKind.Main, enabled = true) {
                browser.openUri(url)
                reporter.note = null
            } }
            NoticeBar(
                note.text, tone = if (left) Tone.Warning else if (note.filed) Tone.Good else Tone.Failed,
                about = note.sent?.takeIf { left }?.let(::unsentSaid).orEmpty(), icon = DittoIcons.OpenInNew.takeIf { note.busy },
                actions = listOfNotNull(open, if (directory != null && reveal != null) NoticeAction("Show".loc) { reveal(directory) } else null),
                onClose = { reporter.note = null },
            )
        } }
    }
}

/**
 * [note] over all the window holds, where its notices stand ([NoticePlace]); below the window's own where one stands
 * there and it is to be [clearOfNotices], which it need not be over the card that covers them.
 */
@Composable
private fun NotePopup(clearOfNotices: Boolean, note: @Composable () -> Unit) {
    val places = LocalPopupPlaces.current
    val own = remember { Any() }
    val gap = with(LocalDensity.current) { NOTICE_TOP.roundToPx() }
    val top = with(LocalDensity.current) { titleBarHeight.roundToPx() } + gap
    val pressed = LocalLayerPresses.current
    val notices = if (clearOfNotices) places?.noticesBut(own).orEmpty() else emptyList()
    // Kept as a notice's place, not a popup's: a view the system draws gives up its strip alone, and stays.
    CompositionLocalProvider(LocalPopupPlaces provides null) {
        widgetPlatform.Popup(ClearOfNotices(top, gap, notices), onDismissRequest = null, focusable = false, onPreviewKeyEvent = null) {
            CompositionLocalProvider(LocalPopupPlaces provides places) { PlacedNotice(Modifier.tellsPresses(pressed), own, content = note) }
        }
    }
}

/** In the window's middle, [top] from its top, or [gap] below those of the [notices] it would stand on there. */
internal class ClearOfNotices(private val top: Int, private val gap: Int, private val notices: List<Rect>) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val left = (windowSize.width - popupContentSize.width) / 2
        var at = top
        for (notice in notices.sortedBy { it.top }) {
            val here = Rect(left.toFloat(), at.toFloat(), (left + popupContentSize.width).toFloat(), (at + popupContentSize.height).toFloat())
            if (notice.overlaps(here)) at = ceil(notice.bottom).toInt() + gap
        }
        return IntOffset(left, at)
    }
}

/** The card: the picture to mark up and crop, what kind of feedback it is, the words, and Save / Submit / Cancel. */
@Composable
private fun BugReportCard(
    reporter: BugReporter,
    draft: BugDraft,
    style: MarkupStyle,
    appName: String,
    onFile: () -> Unit,
    onSubmit: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    // The card's hold on the picture, let go once nothing draws it.
    DisposableEffect(draft) {
        draft.hold()
        onDispose { draft.release() }
    }
    val file by rememberUpdatedState(onFile)
    val submit by rememberUpdatedState(onSubmit)
    val cancel by rememberUpdatedState(onCancel)
    // The picture's keyboard focus, where its tools' keys are heard; it takes the keyboard back as a text mark is ended.
    val focus = remember { FocusRequester() }
    val keys = { event: KeyEvent ->
        val enter = (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed
        when {
            event.key.code == feedbackKey.key -> true
            event.type != KeyEventType.KeyDown -> false
            // Escape and Enter end the text being typed on the picture; Escape then lets go of the mark picked, then cancels.
            draft.markup.editing != null && (enter || event.key == Key.Escape) -> true.also {
                draft.markup.finishText()
                focus.requestFocus()
            }
            // Escape takes a drag back, then lets go of the mark picked, then cancels.
            event.key == Key.Escape && draft.markup.gestureOpen -> true.also { draft.markup.abandon() }
            event.key == Key.Escape && draft.markup.selected != null -> true.also { draft.markup.selected = null }
            event.key == Key.Escape -> true.also { cancel() }
            (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed -> true.also { (submit ?: file)() }
            else -> false
        }
    }
    val scope = rememberCoroutineScope()
    val pick = LocalFilesToAttach.current
    val words = remember { FocusRequester() }
    OverWindow({ reporter.holds(it) || keys(it) }) {
        BugReport(
            // Where it can only be sent, one button does: the design's for a report that only goes one way.
            draft.card, draft.source.name.loc, onSubmit.takeIf { keepsFeedback }, if (onSubmit != null && !keepsFeedback) onSubmit else onFile, onCancel, Modifier.upToHeight(0.94f),
            files = draft.files.map { file -> 
                val most = reporter.limits?.fileBytes
                Attached(file.name, fileSize(file.size), tooBig = onSubmit != null && most != null && file.size > most) { draft.files -= file }
            },
            onAttach = pick?.let {
                {
                    scope.launch {
                        draft.attach(it())
                        // The button has the keyboard by now; what is typed next is about the files.
                        words.requestFocus()
                    }
                }
            },
            keys = {
                KeySaid("Enter", if (onSubmit != null) "submits it".loc(context = "what Enter does to feedback") else "saves it".loc(context = "what Enter does to feedback"))
                KeySaid("Shift Enter", "starts a new line".loc(context = "what Shift Enter does"))
                KeySaid("Esc", "cancels".loc(context = "what Escape does"))
            },
            where = if (onSubmit != null) "in {program}".loc("program" to appName.loc) else "in {program}, kept on this computer".loc("program" to appName.loc),
            aboutFiles = if (onSubmit != null && (draft.sendsDocument || draft.files.any { it.picked })) "Files you attach are sent as they are.".loc else "",
            offersDocument = draft.offersDocument,
            vibes = { VibeChoices(draft) },
            field = { DescriptionField(draft, words) { reporter.writeHeld(draft, keys) } },
        ) {
            if (draft.pictureless != null) {
                Label("The window's picture could not be taken: {why}".loc("why" to draft.pictureless), Modifier.fillMaxWidth(), color = Theme.colors.textMuted)
                return@BugReport
            }
            val resolver = LocalFontFamilyResolver.current
            val density = LocalDensity.current
            val drawing = remember(draft) {
                // One that came back has its drawing.
                draft.drawing ?: MarkupDrawing(draft.picture, TextMeasurer(resolver, Density(1f), LayoutDirection.Ltr), (PIXEL_BLOCK * density.density).roundToInt().coerceAtLeast(4))
                    .also { draft.drawing = it }
            }
            LaunchedEffect(style.tool) { if (style.tool == MarkupTool.PIXELATE) draft.pixelate() }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    MarkupBar(draft.markup, style, drawing, density.density) { focus.requestFocus() }
                    val crop = draft.crop
                    if (crop != null) Label(
                        "Keeping {width} × {height} of {pictureWidth} × {pictureHeight}".loc("width" to crop.width, "height" to crop.height, "pictureWidth" to draft.picture.width, "pictureHeight" to draft.picture.height),
                        Modifier.weight(1f), color = Theme.colors.textMuted, style = Theme.type.small, maxLines = 1,
                    )
                }
                MarkupPicture(draft, drawing, style, focus, Modifier.weight(1f, fill = false).fillMaxWidth())
            }
        }
    }
}

/** As high as what it holds, up to [part] of the room there is. */
private fun Modifier.upToHeight(part: Float) = layout { measurable, room ->
    val most = if (room.hasBoundedHeight) (room.maxHeight * part).roundToInt() else room.maxHeight
    val placed = measurable.measure(room.copy(minHeight = 0, maxHeight = most))
    layout(placed.width, placed.height) { placed.place(0, 0) }
}

/** A key in the card's foot, and what it does. */
@Composable
private fun KeySaid(keys: String, does: String) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Keycaps(keys.split(' '))
    Label(does, color = Theme.colors.textMuted, style = Theme.type.small, maxLines = 1)
}

/**
 * What the person has to say, typed straight away: the card opens with the keyboard here. Tab leaves it, as no words need
 * one. [onShown] is called once it has the keyboard, and as it shows other words than before.
 */
@Composable
private fun DescriptionField(draft: BugDraft, focus: FocusRequester, onShown: () -> Unit) {
    val colors = Theme.colors
    val focuses = androidx.compose.ui.platform.LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // After the one above, which it stands below.
    LaunchedEffect(draft.description) { onShown() }
    // The words with their cursor, which goes after what was written before the field had the keyboard.
    var field by remember { mutableStateOf(TextFieldValue()) }
    val shown = when {
        field.text == draft.description -> field
        field.text.isEmpty() -> TextFieldValue(draft.description, TextRange(draft.description.length))
        else -> field.copy(text = draft.description)
    }
    val handedBack = remember { HandedBackText() }
    AreaFrame(focused, Modifier.fillMaxWidth().height(76.dp)) {
        if (draft.description.isEmpty()) Label(asking(draft.type).loc, color = colors.textMuted)
        // The misspelled words of the text, read again once typing has rested, away from the interface's thread.
        var marked by remember { mutableStateOf(emptyList<toolkit.ui.spell.SpellWord>() to "") }
        var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
        val session = SpellChecking.active
        LaunchedEffect(draft.description, session, session?.revision) {
            if (session == null) {
                marked = emptyList<toolkit.ui.spell.SpellWord>() to ""
                return@LaunchedEffect
            }
            val text = draft.description
            kotlinx.coroutines.delay(SPELL_REST_MILLIS)
            marked = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { session.check(text) } to text
        }
        // Loading the system's checker waits on the system, so away from the interface's thread.
        LaunchedEffect(Unit) { withContext(Dispatchers.Default) { SpellChecking.useFirst(draft.spelling) } }
        val words = marked.takeIf { it.second == draft.description }?.first.orEmpty()
        val underline = colors.warning
        // The word a right click lands on, with the window point it landed at and its suggestions once they are asked for.
        var menu by remember { mutableStateOf<SpellMenuOpen?>(null) }
        val place = remember { WindowPlace() }
        menu?.let { open ->
            LaunchedEffect(open.word) {
                val found = if (session?.repeats(draft.description, open.word) == true) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { session?.suggestions(open.word.text, SPELL_SUGGESTIONS).orEmpty() }
                if (menu?.word === open.word) menu = SpellMenuOpen(open.word, open.at, found)
            }
            open.suggestions?.let { suggestions ->
                PopupMenu(
                    spellItems(draft, open.word, suggestions, session), onDismiss = { menu = null }, at = open.at,
                )
            }
        }
        val textMenu = rememberTextMenu(focus)
        fun type(text: TextFieldValue) {
            field = text
            draft.description = text.text
        }
        BasicTextField(
            shown,
            onValueChange = { if (!handedBack.older(it, shown, draft.description)) type(it) },
            modifier = Modifier.fillMaxSize().focusRequester(focus).onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Tab || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) focuses.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                    true
                }
                .windowPlace(place)
                .pointerInput(words) {
                    awaitEachGesture {
                        val (event, down) = awaitPress(pass = PointerEventPass.Initial)
                        if (!event.buttons.isSecondaryPressed) return@awaitEachGesture
                        val offset = layout?.getOffsetForPosition(down.position) ?: return@awaitEachGesture
                        val word = words.firstOrNull { offset in it.range.first..it.range.last + 1 } ?: return@awaitEachGesture
                        down.consume()
                        menu = SpellMenuOpen(word, place.at(down.position), null)
                    }
                }
                .textMenu(textMenu, shown, { type(it) }) { layout }
                .semantics { if (words.isNotEmpty()) stateDescription = "{count} misspelled".loc(words.size, "{count} misspelled") }
                .drawWithContent {
                    drawContent()
                    val laid = layout ?: return@drawWithContent
                    for (word in words) {
                        if (word.range.last >= laid.layoutInput.text.length) continue
                        for (line in laid.getLineForOffset(word.range.first)..laid.getLineForOffset(word.range.last)) {
                            val from = maxOf(word.range.first, laid.getLineStart(line))
                            val to = minOf(word.range.last + 1, laid.getLineEnd(line, visibleEnd = true))
                            if (to <= from) continue
                            val left = laid.getHorizontalPosition(from, true)
                            val right = laid.getHorizontalPosition(to, true)
                            squiggle(underline, left, right, laid.getLineBottom(line) - 1.5f * density, density)
                        }
                    }
                },
            textStyle = Theme.type.body.copy(color = colors.text),
            cursorBrush = SolidColor(colors.text),
            onTextLayout = { layout = it },
        )
        TextMenuPopup(textMenu, shown, { type(it) })
    }
}

/** The pixels between [a] and [b], whichever way the drag went. */
internal fun spanned(a: Offset, b: Offset): IntRect =
    IntRect(min(a.x, b.x).roundToInt(), min(a.y, b.y).roundToInt(), max(a.x, b.x).roundToInt(), max(a.y, b.y).roundToInt())

/** The picture to crop, as a test finds it. */
internal const val PICTURE_TAG = "bug-report-picture"

/** The picture of a report whose window could not be drawn into one: a report always has one, this is its least. */
private fun noPicture() = org.jetbrains.skia.Bitmap().apply {
    allocN32Pixels(1, 1)
    erase(0)
    setImmutable()
}

/** The file that says why a report has no picture. */
private const val NO_PICTURE = "no-picture.txt"

/** The files every report has. */
private val REPORTS_OWN = setOf("report.json", "full.png", "screenshot.png", "original.png")

/** How long the note shows, in milliseconds: a failure's twice as long. */
private const val NOTE_MILLIS = 4000L

/** How wide a pixelated square is, in dp of the window the picture was taken from. */
private const val PIXEL_BLOCK = 8f

/** A misspelled word of the description a right click landed on: where in the window, and its suggestions once asked (null while they are). */
private class SpellMenuOpen(val word: toolkit.ui.spell.SpellWord, val at: androidx.compose.ui.unit.IntOffset, val suggestions: List<String>?)

/** The menu of a misspelled [word] of the description: its [suggestions] (one replaces the word), Add to dictionary and Ignore. */
private fun spellItems(draft: BugDraft, word: toolkit.ui.spell.SpellWord, suggestions: List<String>, session: toolkit.ui.spell.SpellSession?): List<MenuItem> = buildList {
    // A word written twice running: the fix is deleting it, with the space before it, as Windows offers.
    if (session?.repeats(draft.description, word) == true) {
        add(MenuItem("Delete repeated word".loc) {
            val text = draft.description
            if (word.range.last < text.length && text.substring(word.range) == word.text) {
                val from = (word.range.first downTo 1).firstOrNull { text[it - 1] != ' ' && text[it - 1] != '\t' } ?: 0
                draft.description = text.removeRange(from, word.range.last + 1)
            }
        })
        return@buildList
    }
    if (suggestions.isEmpty()) add(MenuItem("No suggestions".loc, enabled = false))
    for (suggestion in suggestions) add(MenuItem(suggestion) {
        // The word has moved if the text has: nothing is replaced then.
        val text = draft.description
        if (word.range.last < text.length && text.substring(word.range) == word.text) draft.description = text.replaceRange(word.range, suggestion)
    })
    add(MenuItem.SEPARATOR)
    add(MenuItem("Add to dictionary".loc) { session?.addToDictionary(word.text) })
    add(MenuItem("Ignore".loc) { session?.ignore(word.text) })
}

/** How many suggestions the spelling menu offers. */
private const val SPELL_SUGGESTIONS = 6

/** How long typing rests before the description's spelling is read again, in milliseconds. */
private const val SPELL_REST_MILLIS = 400L

/** [this] mark as the report lists it: its kind, the area it covers within a [width] × [height] picture, and its words. */
private fun Mark.note(width: Int, height: Int): toolkit.bugs.BugMark {
    val b = bounds
    val left = b.left.toInt().coerceIn(0, width - 1)
    val top = b.top.toInt().coerceIn(0, height - 1)
    val right = kotlin.math.ceil(b.right).toInt().coerceIn(left + 1, width)
    val bottom = kotlin.math.ceil(b.bottom).toInt().coerceIn(top + 1, height)
    return toolkit.bugs.BugMark(kind.id, PixelArea(left, top, right - left, bottom - top), (this as? TextMark)?.text)
}

/**
 * Runs [work], writing a report, away from the interface's thread to its end: the window closing does not stop it, and
 * on the desktop the program does not end before it has (a thread of its own that is no daemon).
 */
internal expect suspend fun <T> filing(work: suspend () -> T): T


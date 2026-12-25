package toolkit.ui

import com.isycat.compose.ditto.BugReport
import com.isycat.compose.ditto.Attached
import com.isycat.compose.ditto.fileSize
import com.isycat.compose.ditto.AreaFrame
import com.isycat.compose.ditto.Keycaps
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.titleBarHeight
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.fillMaxHeight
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
import toolkit.appshell.keys.KeyRecording
import toolkit.text.loc
import toolkit.ui.spell.SpellChecking
import toolkit.ui.spell.SpellChecker
import toolkit.ui.spell.squiggle
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import toolkit.bugs.PixelArea
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * F12 in a window: a person's feedback, a bug or anything else. The window's picture is taken from its own surface as F12 goes down ([capture]),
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
        draft = null
        held.end()
    }

    private val held = HeldKeys()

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
     * Takes F12 (down, up and typed) where it is the key, with no modifier held; a report starts as it goes down. True
     * where it took the key. A window whose program has its own use for the key asks this only where it has none now, and
     * a keys page recording keys ([KeyRecording]) has F12 as any other.
     */
    fun key(event: KeyEvent): Boolean {
        if (holds(event)) return true
        if (event.key != Key.F12 || source() == null || KeyRecording.active) return false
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
            BugSource(from.app, from.version, from.name, attachments = { attached }, reportsTo = from.reportsTo, project = { open })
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
                capturing = false
                held.end()
                if (!closed) note = BugNote(false, "The window's picture could not be taken: {why}".loc("why" to ((failure.cause ?: failure).message ?: "nothing was drawn".loc)))
                return@launch
            }
            capturing = false
            if (closed) picture.close() else draft = BugDraft(picture, source, scope, spelling)
        }
    }

    /** Puts the card away, filing nothing. */
    fun cancel() {
        draft = null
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
     * and the report is staged and opened on a thread of its own.
     */
    fun submit(open: BugDraft) {
        if (submitter == null) return
        sendDraft(open, submitOnline = true)
    }

    private fun sendDraft(open: BugDraft, submitOnline: Boolean) {
        if (open.description.isBlank() || draft !== open) return
        val feedback = Feedback(open.type ?: return open.askType(), open.vibe)
        open.markup.finishText()
        draft = null
        held.end()
        // The person's own files stay on this computer: what may be sent online is not decided yet.
        val files = open.files.filter { !submitOnline || !it.picked }
        val source = open.source.let { from ->
            BugSource(from.app, from.version, from.name, attachments = { files.associate { it.name to it.read() } }, reportsTo = from.reportsTo, project = from.project)
        }
        val description = open.description
        val crop = open.crop ?: IntRect(0, 0, open.picture.width, open.picture.height)
        val marks = open.markup.marks
        // Drawn here, as the card drew them; encoded and written away from the interface's thread.
        val marked = open.drawing?.takeIf { marks.isNotEmpty() }?.flatten(marks)
        // What was pixelated or redacted stays hidden in the original too: it has those marks alone drawn in.
        val hiding = marks.filter { it.kind == MarkKind.PIXELATE || it.kind == MarkKind.REDACT }
        val original = if (marked == null || hiding.isEmpty()) null else open.drawing?.flatten(hiding)
        val noted = marks.map { it.note(open.picture.width, open.picture.height) }
        open.hold()
        if (submitOnline) {
            note = BugNote(true, "Opening your feedback in the browser…".loc, busy = true)
        }
        scope.launch {
            // Written to its end even where the window closes or the program quits meanwhile ([filing]).
            val result = filing {
                runCatching {
                    // One that can't be read is said, rather than left out in silence.
                    val bytes = source.attachments()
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
                        if (submitOnline) {
                            checkNotNull(submitter)().submit(
                                description, source, windowArea, cropArea, full, shotPng, originalPng, noted, feedback,
                            )
                        } else {
                            filer().file(
                                description, source, windowArea, cropArea, full, shotPng, originalPng, noted, feedback,
                            )
                        }
                    } finally {
                        part.close()
                    }
                }
            }
            marked?.close()
            original?.close()
            open.release()
            note = if (submitOnline) {
                result.fold(
                    { BugNote(true, "Your feedback is open in the browser".loc) },
                    { BugNote(false, "The feedback could not be submitted: {why}".loc("why" to it.message)) },
                )
            } else {
                result.fold(
                    { BugNote(true, "Feedback saved in {directory}".loc("directory" to it), it) },
                    { BugNote(false, "The feedback could not be saved: {why}".loc("why" to it.message)) },
                )
            }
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

    /** Attaches [more], each under a name of its own that a report can keep it by. */
    fun attach(more: List<BugFile>) {
        for (file in more) {
            val plain = file.name.replace(Regex("[/\\\\:]"), "_").trimStart('.').ifBlank { "file" }
            val dot = plain.lastIndexOf('.').takeIf { it > 0 } ?: plain.length
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) plain else plain.substring(0, dot) + " $it" + plain.substring(dot) }
                .first { name -> files.none { it.name.equals(name, ignoreCase = true) } && name.lowercase() !in REPORTS_OWN }
            files += BugFile(name, file.size, true, file.read)
        }
    }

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

    /** Who still uses [picture]: the card while it shows, and the report being written from it. Closed at none. */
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

/** A file that goes with feedback: one the person [picked], or one the program attached. [read] is asked for its bytes as the report is written. */
class BugFile(val name: String, val size: Long, internal val picked: Boolean = true, internal val read: () -> ByteArray)

/** Asks the person for files to attach to feedback in this window, none where they choose none; null where a window can't ask. */
val LocalFilesToAttach = staticCompositionLocalOf<(suspend () -> List<BugFile>)?> { null }

/** What the notice of a report says: whether a report was [filed], in [directory] as its filer named it, [text] in a line. */
class BugNote(val filed: Boolean, val text: String, val directory: String? = null, /** Whether it is still under way. */ internal val busy: Boolean = false)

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
            if (note.busy) return@LaunchedEffect
            kotlinx.coroutines.delay(if (note.filed) NOTE_MILLIS else NOTE_MILLIS * 2)
            if (reporter.note === note) reporter.note = null
        }
        widgetPlatform.Popup(UnderTitleBar(with(LocalDensity.current) { (titleBarHeight + 8.dp).roundToPx() }), onDismissRequest = null, focusable = false, onPreviewKeyEvent = null) {
            val reveal = reporter.reveal
            val directory = note.directory
            NoticeBar(
                note.text, tone = if (note.filed) Tone.Good else Tone.Failed, icon = DittoIcons.OpenInNew.takeIf { note.busy },
                actions = if (directory != null && reveal != null) listOf(NoticeAction("Show".loc) { reveal(directory) }) else emptyList(),
                onClose = { reporter.note = null },
            )
        }
    }
}

/** Where the window's notices stand ([NoticePlace]), for one over all it holds: [top] from the window's top, in the middle. */
private class UnderTitleBar(private val top: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset((windowSize.width - popupContentSize.width) / 2, top)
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
    DisposableEffect(draft) { onDispose { draft.release() } }
    val file by rememberUpdatedState(onFile)
    val submit by rememberUpdatedState(onSubmit)
    val cancel by rememberUpdatedState(onCancel)
    // The picture's keyboard focus, where its tools' keys are heard; it takes the keyboard back as a text mark is ended.
    val focus = remember { FocusRequester() }
    val keys = { event: KeyEvent ->
        val enter = (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed
        when {
            event.key == Key.F12 -> true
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
    OverWindow({ reporter.holds(it) || keys(it) }) {
        BugReport(
            draft.card, draft.source.name.loc, onSubmit, onFile, onCancel, Modifier.fillMaxHeight(0.94f),
            files = draft.files.map { file -> Attached(file.name, fileSize(file.size)) { draft.files -= file } },
            onAttach = pick?.let { { scope.launch { draft.attach(it()) } } },
            keys = {
                KeySaid("Enter", if (onSubmit != null) "submits it".loc(context = "what Enter does to feedback") else "saves it".loc(context = "what Enter does to feedback"))
                KeySaid("Shift Enter", "starts a new line".loc(context = "what Shift Enter does"))
                KeySaid("Esc", "cancels".loc(context = "what Escape does"))
            },
            where = if (onSubmit != null) "in {program}".loc("program" to appName.loc) else "in {program}, kept on this computer".loc("program" to appName.loc),
            aboutFiles = if (onSubmit != null && draft.files.any { it.picked }) "Files you attach are kept with Save feedback. They can't be submitted yet.".loc else "",
            vibes = { VibeChoices(draft) },
            field = { DescriptionField(draft) { reporter.writeHeld(draft, keys) } },
        ) {
            val resolver = LocalFontFamilyResolver.current
            val density = LocalDensity.current
            val drawing = remember(draft) {
                MarkupDrawing(draft.picture, TextMeasurer(resolver, Density(1f), LayoutDirection.Ltr), (PIXEL_BLOCK * density.density).roundToInt().coerceAtLeast(4))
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
private fun DescriptionField(draft: BugDraft, onShown: () -> Unit) {
    val colors = Theme.colors
    val focus = remember { FocusRequester() }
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
        BasicTextField(
            shown,
            onValueChange = {
                field = it
                draft.description = it.text
            },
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
    }
}

/** The pixels between [a] and [b], whichever way the drag went. */
internal fun spanned(a: Offset, b: Offset): IntRect =
    IntRect(min(a.x, b.x).roundToInt(), min(a.y, b.y).roundToInt(), max(a.x, b.x).roundToInt(), max(a.y, b.y).roundToInt())

/** The picture to crop, as a test finds it. */
internal const val PICTURE_TAG = "bug-report-picture"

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
internal expect suspend fun <T> filing(work: () -> T): T


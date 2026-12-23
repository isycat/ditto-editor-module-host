package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Metrics
import toolkit.ui.Shape
import toolkit.ui.rememberHover
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.BrowserHost
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.EditorPopup
import toolkit.ui.Label
import toolkit.ui.TextInput
import toolkit.ui.Theme

/**
 * Where a page's program asks which file to open or to save to, and which directory to work in: in the page itself,
 * among the origin's own files ([HostPlatform.files]), as a browser has no file dialog that hands back a path. A file to
 * open can come from the person's computer too ([computer]): picked in the browser's file picker or dropped on the page,
 * it is kept among the origin's files and opened from there; a directory, worked in where it is or as a copy, as the
 * browser allows ([DirectoriesOpen]). [BrowserDialogLayer] shows each question as it is asked.
 */
class BrowserDialogs(
    private val platform: HostPlatform = systemHost,
    private val computer: ComputerFiles = BrowserComputerFiles(platform),
) : HostDialogs {
    /** The question being asked, which [BrowserDialogLayer] shows; null while none is. */
    internal var asked: Asked? by mutableStateOf(null)
        private set

    /**
     * A question: its [title], the path it starts at, the files or directories to pick from, and where its answer goes.
     * A question of a file to open ([opens]) takes one from the computer too, of its [patterns] (`*.note`); one of a
     * directory, one picked there, opened as [directories] says.
     */
    internal class Asked(
        val title: String,
        val start: String,
        val choices: List<FilePath>,
        val action: String,
        val patterns: List<String> = emptyList(),
        val opens: Boolean = false,
        val directories: DirectoriesOpen = DirectoriesOpen.NOT,
        val saves: Boolean = false,
    ) {
        val answer = CompletableDeferred<FilePath?>()

        /** The file to save to that is there already, once answered with: answered again, it is written over. */
        var replacing: FilePath? by mutableStateOf(null)
            internal set

        /** Whether the browser is asked for a directory now, or one is being copied. */
        var picking: Boolean by mutableStateOf(false)
            internal set

        /** How many files of a directory being copied are, of how many; null while none is. */
        var copied: Pair<Int, Int>? by mutableStateOf(null)
            internal set

        /** Why the last file or directory from the computer was not taken; null while none was refused. */
        var refused: String? by mutableStateOf(null)
            internal set
    }

    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
        ask(Asked(title, "", allFiles().filter { file -> matches(file.name, patterns) }, "Open".loc, patterns, opens = true))

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        ask(Asked(title, suggested.text, emptyList(), "Save".loc, saves = true))

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? {
        val directories = allFiles().mapNotNull { it.parent }.distinct().sorted()
        val mounted = (platform as? BrowserHost)?.mounted().orEmpty()
        return ask(
            Asked(title, directory?.text ?: ROOT.text, (listOf(ROOT) + mounted + directories).distinct(), "Open".loc, directories = computer.directories),
        )
    }

    /** Shows the browser's picker for the question of a directory, and answers it with the one picked, copied first where it must be. */
    suspend fun pickDirectoryFromComputer() {
        val question = asked?.takeIf { it.directories != DirectoriesOpen.NOT && !it.picking } ?: return
        question.picking = true
        question.refused = null
        try {
            computer.pickDirectory { done, of -> question.copied = done to of }?.let { question.answer.complete(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            question.refused = failure.message ?: failure::class.simpleName
        } finally {
            question.picking = false
            question.copied = null
        }
    }

    /**
     * Answers the question with the path typed. One of a file to save to asks once more where there is a file already,
     * as a system's own dialog does, and takes no directory.
     */
    suspend fun answer(path: FilePath) {
        val question = asked ?: return
        question.refused = null
        if (question.saves && question.replacing != path) {
            question.replacing = null
            try {
                if (!platform.allow(path)) throw FileProblem("The browser was not allowed to use {file}".loc("file" to path.name))
                when (platform.files.kind(path)) {
                    FileKind.DIRECTORY -> throw FileProblem("{file} is a directory".loc("file" to path.name))
                    FileKind.FILE -> return run { question.replacing = path }
                    null -> {}
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                question.refused = failure.message ?: failure::class.simpleName
                return
            }
        }
        question.answer.complete(path)
    }

    /** Whether a question of a file to open is being asked, which a file from the computer answers. */
    val opening: Boolean get() = asked?.opens == true

    /** Whether files are being dragged over the page, for the place to drop them on to show it. */
    internal var dropping: Boolean by mutableStateOf(false)

    /** Shows the browser's file picker for the question of a file to open, and answers it with the file picked. */
    suspend fun pickFromComputer() {
        val question = asked?.takeIf { it.opens } ?: return
        take(question, computer.pick(question.patterns))
    }

    /** Answers the question of a file to open with [files] dropped on the page: the first of the types it asks for. */
    suspend fun dropped(files: List<ComputerFile>) {
        val question = asked?.takeIf { it.opens } ?: return
        take(question, files)
    }

    private suspend fun take(question: Asked, files: List<ComputerFile>) {
        if (files.isEmpty()) return
        val taken = files.firstOrNull { matches(it.name, question.patterns) }
        if (taken == null) {
            question.refused = "{files} is not a {types} file".loc(
                files.size, "{files} are not {types} files",
                "files" to files.joinToString { it.name }, "types" to typesOf(question.patterns),
            )
            return
        }
        question.answer.complete(computer.keep(taken))
    }

    private suspend fun allFiles(): List<FilePath> = platform.filesOf(ROOT) { true }

    private suspend fun ask(question: Asked): FilePath? {
        asked = question
        return try {
            question.answer.await()
        } finally {
            if (asked === question) asked = null
        }
    }

    internal companion object {
        val ROOT = FilePath.of("/")

        /** [patterns] as a person reads them: `.note, .txt`. */
        fun typesOf(patterns: List<String>): String = patterns.joinToString(", ") { it.removePrefix("*") }
    }
}

/**
 * The question [dialogs] is asking, over the page dimmed beneath it, in a frame as the host's other dialogs stand in: its
 * title and close button on top, its buttons at the foot. A question of a file to open leads with the computer's files:
 * one place to drop a file on, or to choose one in the browser's picker, naming the types it takes; under it, any files
 * kept in this browser, each opened by a click. A question of a directory leads with the computer's too, saying whether
 * it is worked in where it is or copied. Any but that of a file takes a typed path, or one of those kept.
 */
@Composable
fun BrowserDialogLayer(dialogs: BrowserDialogs) {
    val asked = dialogs.asked ?: return
    val scope = rememberCoroutineScope()
    var typed by remember(asked) { mutableStateOf(asked.start) }
    val typing = !asked.opens
    fun cancel() = asked.answer.complete(null)
    fun answer() {
        val text = typed.trim()
        if (text.isNotEmpty()) scope.launch { dialogs.answer(FilePath.of(if (text.startsWith("/")) text else "/$text")) }
    }
    Box(Modifier.fillMaxSize().background(Theme.colors.scrim))
    EditorPopup(
        onDismissRequest = ::cancel, alignment = Alignment.Center, focusable = true,
        onPreviewKeyEvent = { event ->
            event.type == KeyEventType.KeyDown && when (event.key) {
                Key.Escape -> true.also { cancel() }
                // Replacing a file takes its button: a key held or pressed twice must not.
                Key.Enter, Key.NumPadEnter -> typing && typed.isNotBlank() && true.also { if (asked.replacing == null) answer() }
                else -> false
            }
        },
    ) {
        Column(
            Modifier.width(DIALOG_WIDTH).clip(Shape).background(Theme.colors.panel)
                .border(1.dp, Theme.colors.borderStrong, Shape),
        ) {
            Row(
                Modifier.fillMaxWidth().background(Theme.colors.header).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(asked.title, Modifier.weight(1f), style = Theme.type.heading)
                IconButton(Icons.Close, "Close".loc, onClick = ::cancel)
            }
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                if (asked.opens) {
                    DropZone(BrowserDialogs.typesOf(asked.patterns), dialogs.dropping) { scope.launch { dialogs.pickFromComputer() } }
                }
                if (asked.directories != DirectoriesOpen.NOT) DirectoryPick(asked) { scope.launch { dialogs.pickDirectoryFromComputer() } }
                asked.refused?.let { why ->
                    Spacer(Modifier.height(10.dp))
                    Warning(why, Theme.colors.error)
                }
                if (asked.directories != DirectoriesOpen.NOT) {
                    Spacer(Modifier.height(16.dp))
                    Label("Or one the page has already".loc, style = Theme.type.small, color = Theme.colors.textMuted)
                    Spacer(Modifier.height(6.dp))
                }
                if (typing) {
                    TextInput(typed, onCommit = { typed = it; asked.replacing = null }, Modifier.fillMaxWidth(), placeholder = "/name".loc, live = true)
                }
                asked.replacing?.let { file ->
                    Spacer(Modifier.height(10.dp))
                    Warning("{file} is there already. Replacing it loses what it holds now.".loc("file" to file.name), Theme.colors.warning)
                }
                if (asked.choices.isNotEmpty()) {
                    Spacer(Modifier.height(if (asked.opens) 16.dp else 10.dp))
                    if (asked.opens) {
                        Label("Kept in this browser".loc, style = Theme.type.small, color = Theme.colors.textMuted)
                        Spacer(Modifier.height(4.dp))
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = KEPT_HEIGHT)) {
                        items(asked.choices) { choice ->
                            // Opening, a click on a kept file opens it; otherwise it fills the path, to change or answer with.
                            KeptFile(choice.text, if (asked.directories == DirectoriesOpen.NOT) Icons.File else Icons.Directory, chosen = typing && choice.text == typed) {
                                if (asked.opens) asked.answer.complete(choice) else typed = choice.text
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                Button("Cancel".loc, onClick = ::cancel)
                if (typing) Button(if (asked.replacing != null) "Replace".loc else asked.action, primary = asked.directories == DirectoriesOpen.NOT, enabled = typed.isNotBlank(), onClick = ::answer)
            }
        }
    }
}

/**
 * Where a file to open is dropped, or chosen by the browser's picker through its button ([pick]); it names the [types]
 * it takes, and shows in the accent colour while files are dragged over the page ([dropping]).
 */
@Composable
private fun DropZone(types: String, dropping: Boolean, pick: () -> Unit) {
    val edge = if (dropping) Theme.colors.accent else Theme.colors.borderStrong
    Column(
        Modifier.fillMaxWidth().clip(Shape)
            .background(if (dropping) Theme.colors.selection else Theme.colors.field)
            .drawBehind {
                val width = 1.5.dp.toPx()
                val dash = 6.dp.toPx()
                drawRoundRect(
                    edge,
                    topLeft = Offset(width / 2, width / 2),
                    size = Size(size.width - width, size.height - width),
                    cornerRadius = CornerRadius(Metrics.radius.toPx()),
                    style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash / 1.5f))),
                )
            }
            .padding(vertical = 22.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Import, tint = if (dropping) Theme.colors.accent else Theme.colors.textSecondary, size = 26.dp)
        Spacer(Modifier.height(10.dp))
        Label("Drop a file here".loc, style = Theme.type.heading)
        Spacer(Modifier.height(4.dp))
        Label(types, style = Theme.type.small, color = Theme.colors.textMuted)
        Spacer(Modifier.height(14.dp))
        Button("Choose a file on this computer".loc, icon = Icons.File, onClick = pick)
    }
}

@Composable
private fun Warning(text: String, color: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Warning, tint = color, size = 14.dp)
    Spacer(Modifier.width(6.dp))
    Label(text, color = color, maxLines = 3)
}

/** The button that picks a directory on the computer, and what opening it does to the files there; while it is copied, how far that is. */
@Composable
private fun DirectoryPick(asked: BrowserDialogs.Asked, pick: () -> Unit) {
    Button("Choose a directory on this computer".loc, icon = Icons.Directory, primary = true, enabled = !asked.picking, onClick = pick)
    Spacer(Modifier.height(8.dp))
    val copied = asked.copied
    Label(
        when {
            copied != null -> "Copying: {done} of {count} files".loc("done" to copied.first, "count" to copied.second)
            asked.directories == DirectoriesOpen.IN_PLACE -> "Its files are opened and saved where they are.".loc
            else -> "This page works on a copy. What you save stays in this browser, and the files on your computer don't change.".loc
        },
        style = Theme.type.small, color = Theme.colors.textSecondary, maxLines = 3,
    )
}

/** One of the files or directories kept in this browser, [chosen] where it is the path typed; a click [choose]s it. */
@Composable
private fun KeptFile(name: String, icon: ImageVector, chosen: Boolean, choose: () -> Unit) {
    val hover = rememberHover()
    Row(
        Modifier.fillMaxWidth().height(28.dp).clip(Shape)
            .background(
                when {
                    chosen -> Theme.colors.selection
                    hover.hovered -> Theme.colors.hover
                    else -> Color.Transparent
                },
            )
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = choose)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, size = 14.dp)
        Spacer(Modifier.width(8.dp))
        Label(name.removePrefix("/").ifEmpty { "/" })
    }
}

private val DIALOG_WIDTH = 440.dp

// About eight kept files show before the list scrolls.
private val KEPT_HEIGHT = 230.dp

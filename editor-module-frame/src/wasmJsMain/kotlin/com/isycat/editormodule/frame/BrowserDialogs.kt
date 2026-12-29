package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.isycat.compose.ditto.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import com.isycat.compose.ditto.AnswerRow
import com.isycat.compose.ditto.DialogFrame
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.DropZone
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.pressable
import toolkit.ui.OverWindow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.editormodule.extension.SaveType
import com.isycat.editormodule.host.SaveChoice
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
import toolkit.files.fileNameMatches
import toolkit.text.loc
import com.isycat.compose.ditto.Button
import toolkit.ui.TextInput
import toolkit.ui.middleButtonAutoScroll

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
     * directory, one picked there, opened as [directories] says. One of where to save ([saves]) can have [types] to choose from.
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
        val types: List<SaveType> = emptyList(),
        type: SaveType? = null,
    ) {
        /** Which of [types] it is saved as; null where there is no choice. */
        var type: SaveType? by mutableStateOf(type)

        /**
         * Has it saved as [chosen], and gives [typed] as that names it: an ending of any of [types] is the type's, not the
         * name's, and goes for the one [chosen] has, a project's directory having none.
         */
        fun choose(chosen: SaveType, typed: String): String {
            type = chosen
            replacing = null
            val ending = types.flatMap { it.extensions }.filter { typed.endsWith(".$it", ignoreCase = true) }.maxByOrNull { it.length } ?: return typed
            return typed.dropLast(ending.length + 1) + (chosen.extensions.firstOrNull()?.let { ".$it" } ?: "")
        }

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
        ask(Asked(title, "", allFiles().filter { file -> fileNameMatches(file.name, patterns) }, "Open".loc, patterns, opens = true))

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        ask(Asked(title, suggested.text, emptyList(), "Save".loc, saves = true))

    override suspend fun saveAs(title: String, suggested: FilePath, types: List<SaveType>, type: SaveType): SaveChoice? {
        val question = Asked(title, suggested.text, emptyList(), "Save".loc, saves = true, types = types, type = type)
        val file = ask(question) ?: return null
        return SaveChoice(file, question.type ?: type)
    }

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
     * as a system's own dialog does, and takes no directory. A name with the ending of another of the question's types is
     * saved as that one; one with no type's ending gets the chosen one's.
     */
    suspend fun answer(typed: FilePath) {
        val question = asked ?: return
        val path = question.type?.takeUnless { it.directory || it.names(typed) }?.let { chosen ->
            question.types.firstOrNull { it.names(typed) }?.let { other -> typed.also { question.type = other } } ?: typed.sibling("${typed.name}.${chosen.extensions.first()}")
        } ?: typed
        question.refused = null
        if (question.saves && question.replacing != path) {
            question.replacing = null
            try {
                if (!platform.allow(path)) throw FileProblem("The browser was not allowed to use {file}".loc("file" to path.name))
                when (platform.files.kind(path)) {
                    FileKind.DIRECTORY -> if (question.type?.takes(path) != true) throw FileProblem("{file} is a directory".loc("file" to path.name))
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

    /** Whether a project saved as this goes into [directory], which is there already. */
    private suspend fun SaveType.takes(directory: FilePath): Boolean {
        if (!this.directory || !intoEmpty) return false
        val (directories, files) = platform.files.entries(directory).partition { it.kind == FileKind.DIRECTORY }
        return com.isycat.compose.ditto.FileKind(name, emptyList(), "", true).takes(files.map { it.path.name }, directories.map { it.path.name })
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
        val taken = files.firstOrNull { fileNameMatches(it.name, question.patterns) }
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

        /** [patterns] as a person reads them: `.note, .txt`; nothing where any file will do. */
        fun typesOf(patterns: List<String>): String = if ("*" in patterns) "" else patterns.joinToString(", ") { it.removePrefix("*") }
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
    OverWindow(
        onPreviewKey = { event ->
            event.type == KeyEventType.KeyDown && when (event.key) {
                Key.Escape -> true.also { cancel() }
                // Replacing a file takes its button: a key held or pressed twice must not.
                Key.Enter, Key.NumPadEnter -> typing && typed.isNotBlank() && true.also { if (asked.replacing == null) answer() }
                else -> false
            }
        },
    ) {
        DialogFrame(
            asked.title, { cancel() }, Modifier.width(DialogWidth.Question), closes = true,
            foot = {
                if (typing) AnswerRow(if (asked.replacing != null) "Replace".loc else asked.action, { answer() }, onCancel = { cancel() }, enabled = typed.isNotBlank(), gap = 8.dp)
                else Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) { Button("Cancel".loc, { cancel() }) }
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp), Arrangement.spacedBy(10.dp)) {
                val quiet = Ditto.colors.onSurfaceVariant
                if (asked.opens) {
                    DropZone(
                        BrowserDialogs.typesOf(asked.patterns),
                        if (dialogs.dropping) Modifier.background(Ditto.colors.primary.copy(alpha = 0.12f), RoundedCornerShape(20.dp)) else Modifier,
                        "Drop a file here".loc,
                    ) { scope.launch { dialogs.pickFromComputer() } }
                }
                if (asked.directories != DirectoriesOpen.NOT) DirectoryPick(asked) { scope.launch { dialogs.pickDirectoryFromComputer() } }
                asked.refused?.let { why -> NoticeBar(why, Modifier.fillMaxWidth(), tone = Tone.Failed, inPanel = true) }
                if (asked.directories != DirectoriesOpen.NOT) Text("Or one the page has already".loc, Modifier.padding(top = 6.dp), Ditto.type.caption, quiet)
                if (typing) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    TextInput(typed, onCommit = { typed = it; asked.replacing = null }, Modifier.weight(1f), placeholder = "/name".loc, live = true)
                    asked.type?.let { type ->
                        SelectField(asked.types.map { Option(it, it.label()).apply { tip = it.about.loc } }, type, { chosen ->
                            typed = asked.choose(chosen, typed)
                        }, "", Modifier.width(TYPE_WIDTH))
                    }
                }
                asked.replacing?.let { file ->
                    NoticeBar("{file} is there already. Replacing it loses what it holds now.".loc("file" to file.name), Modifier.fillMaxWidth(), tone = Tone.Warning, inPanel = true)
                }
                if (asked.choices.isNotEmpty()) {
                    if (asked.opens) Text("Kept in this browser".loc, Modifier.padding(top = 6.dp), Ditto.type.caption, quiet)
                    val list = rememberLazyListState()
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = KEPT_HEIGHT).middleButtonAutoScroll(list), list) {
                        items(asked.choices) { choice ->
                            // Opening, a click on a kept file opens it; otherwise it fills the path, to change or answer with.
                            KeptFile(choice.text, if (asked.directories == DirectoriesOpen.NOT) DittoIcons.Draft else DittoIcons.Folder, chosen = typing && choice.text == typed) {
                                if (asked.opens) asked.answer.complete(choice) else typed = choice.text
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The button that picks a directory on the computer, and what opening it does to the files there; while it is copied, how far that is. */
@Composable
private fun DirectoryPick(asked: BrowserDialogs.Asked, pick: () -> Unit) {
    Button("Choose a directory on this computer".loc, pick, icon = DittoIcons.FolderOpen, enabled = !asked.picking)
    val copied = asked.copied
    Text(
        when {
            copied != null -> "Copying: {done} of {count} files".loc("done" to copied.first, "count" to copied.second)
            asked.directories == DirectoriesOpen.IN_PLACE -> "Its files are opened and saved where they are.".loc
            else -> "This page works on a copy. What you save stays in this browser, and the files on your computer don't change.".loc
        },
        style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant, lines = 3,
    )
}

/** One of the files or directories kept in this browser, [chosen] where it is the path typed; a click [choose]s it. */
@Composable
private fun KeptFile(name: String, icon: ImageVector, chosen: Boolean, choose: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().height(Ditto.sizes.menuRow).pressable(shape, ground = if (chosen) Ditto.colors.secondaryContainer else Color.Transparent, onClick = choose).padding(horizontal = 8.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, size = Ditto.sizes.smallIcon, tint = Ditto.colors.onSurfaceVariant)
        Text(name.removePrefix("/").ifEmpty { "/" }, Modifier.weight(1f))
    }
}

/** Its name in the list of types: "One file (.note)", a project's directory by its name alone. */
private fun SaveType.label(): String = if (directory) name.loc else "${name.loc} (${extensions.joinToString(", ") { ".$it" }})"

// As the desktop's picker has it: "Project directory (for git)" stands in it whole.
private val TYPE_WIDTH = 220.dp

// About eight kept files show before the list scrolls.
private val KEPT_HEIGHT = 230.dp

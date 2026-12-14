package com.isycat.editormodule.frame

import androidx.compose.foundation.background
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
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import toolkit.files.FilePath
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
 * it is kept among the origin's files and opened from there. [BrowserDialogLayer] shows each question as it is asked.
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
     * A question of a file to open ([opens]) takes one from the computer too, of its [patterns] (`*.note`).
     */
    internal class Asked(
        val title: String,
        val start: String,
        val choices: List<FilePath>,
        val action: String,
        val patterns: List<String> = emptyList(),
        val opens: Boolean = false,
    ) {
        val answer = CompletableDeferred<FilePath?>()

        /** Why the last file from the computer was not taken; null while none was refused. */
        var refused: String? by mutableStateOf(null)
            internal set
    }

    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
        ask(Asked(title, "", allFiles().filter { file -> matches(file.name, patterns) }, "Open".loc, patterns, opens = true))

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        ask(Asked(title, suggested.text, emptyList(), "Save".loc))

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? {
        val directories = allFiles().mapNotNull { it.parent }.distinct().sorted()
        return ask(Asked(title, directory?.text ?: ROOT.text, (listOf(ROOT) + directories).distinct(), "Open".loc))
    }

    /** Whether a question of a file to open is being asked, which a file from the computer answers. */
    val opening: Boolean get() = asked?.opens == true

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

    private companion object {
        val ROOT = FilePath.of("/")

        /** [patterns] as a person reads them: `.note, .txt`. */
        fun typesOf(patterns: List<String>): String = patterns.joinToString(", ") { it.removePrefix("*") }
    }
}

/**
 * The question [dialogs] is asking, over the page: a path to type, the files to pick it from, and its answer's buttons; a
 * question of a file to open offers the computer's files too, picked in the browser's picker or dropped on the page.
 */
@Composable
fun BrowserDialogLayer(dialogs: BrowserDialogs) {
    val asked = dialogs.asked ?: return
    val scope = rememberCoroutineScope()
    var typed by remember(asked) { mutableStateOf(asked.start) }
    fun answer() {
        val text = typed.trim()
        asked.answer.complete(if (text.isEmpty()) null else FilePath.of(if (text.startsWith("/")) text else "/$text"))
    }
    EditorPopup(onDismissRequest = { asked.answer.complete(null) }, alignment = Alignment.Center, focusable = true) {
        Column(Modifier.width(460.dp).background(Theme.colors.panel).padding(18.dp)) {
            Label(asked.title, style = Theme.type.heading)
            Spacer(Modifier.height(10.dp))
            if (asked.opens) {
                Button("Choose a file on this computer".loc, Modifier.fillMaxWidth()) {
                    scope.launch { dialogs.pickFromComputer() }
                }
                Spacer(Modifier.height(6.dp))
                Label("Or drop one anywhere on the page.".loc, color = Theme.colors.textSecondary)
                asked.refused?.let { why ->
                    Spacer(Modifier.height(6.dp))
                    Label(why, color = Theme.colors.error, maxLines = 3)
                }
                Spacer(Modifier.height(14.dp))
                Label(
                    if (asked.choices.isEmpty()) "No files are kept in this browser yet.".loc else "Kept in this browser".loc,
                    color = Theme.colors.textSecondary,
                )
            }
            if (!asked.opens || asked.choices.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                TextInput(typed, onCommit = { typed = it }, Modifier.fillMaxWidth(), placeholder = "/name".loc, live = true)
            }
            if (asked.choices.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(asked.choices) { choice ->
                        Label(
                            // Opening, a click on a kept file opens it; otherwise it fills the path, to change or answer with.
                            choice.text,
                            Modifier.fillMaxWidth().clickable { if (asked.opens) asked.answer.complete(choice) else typed = choice.text }
                                .padding(vertical = 4.dp),
                            color = if (choice.text == typed) Theme.colors.accent else Theme.colors.text,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button("Cancel".loc) { asked.answer.complete(null) }
                if (!asked.opens || asked.choices.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Button(asked.action, primary = !asked.opens, enabled = typed.isNotBlank()) { answer() }
                }
            }
        }
    }
}

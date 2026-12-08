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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostPlatform
import com.isycat.editormodule.host.systemHost
import kotlinx.coroutines.CompletableDeferred
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.EditorPopup
import toolkit.ui.Label
import toolkit.ui.TextInput
import toolkit.ui.Theme

/**
 * Where a page's program asks which file to open or to save to, and which directory to work in: in the page itself,
 * among the origin's own files ([HostPlatform.files]), as a browser has no file dialog that hands back a path.
 * [BrowserDialogLayer] shows each question as it is asked.
 */
class BrowserDialogs(private val platform: HostPlatform = systemHost) : HostDialogs {
    /** The question being asked, which [BrowserDialogLayer] shows; null while none is. */
    internal var asked: Asked? by mutableStateOf(null)
        private set

    /** A question: its [title], the path it starts at, the files or directories to pick from, and where its answer goes. */
    internal class Asked(val title: String, val start: String, val choices: List<FilePath>, val action: String) {
        val answer = CompletableDeferred<FilePath?>()
    }

    override suspend fun openFile(title: String, directory: FilePath?, patterns: List<String>, description: String): FilePath? =
        ask(title, "", allFiles().filter { file -> patterns.any { matches(file, it) } }, "Open".loc)

    override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String): FilePath? =
        ask(title, suggested.text, emptyList(), "Save".loc)

    override suspend fun chooseDirectory(title: String, directory: FilePath?): FilePath? {
        val directories = allFiles().mapNotNull { it.parent }.distinct().sorted()
        return ask(title, directory?.text ?: ROOT.text, (listOf(ROOT) + directories).distinct(), "Open".loc)
    }

    private suspend fun allFiles(): List<FilePath> = platform.filesOf(ROOT) { true }

    private suspend fun ask(title: String, start: String, choices: List<FilePath>, action: String): FilePath? {
        val question = Asked(title, start, choices, action)
        asked = question
        return try {
            question.answer.await()
        } finally {
            if (asked === question) asked = null
        }
    }

    private companion object {
        val ROOT = FilePath.of("/")

        /** Whether [file] is one of [pattern]'s (`*.note`, or `*` for any). */
        fun matches(file: FilePath, pattern: String): Boolean =
            pattern == "*" || pattern == "*.*" || file.name.endsWith(pattern.removePrefix("*"), ignoreCase = true)
    }
}

/** The question [dialogs] is asking, over the page: a path to type, the files to pick it from, and its answer's buttons. */
@Composable
fun BrowserDialogLayer(dialogs: BrowserDialogs) {
    val asked = dialogs.asked ?: return
    var typed by remember(asked) { mutableStateOf(asked.start) }
    fun answer() {
        val text = typed.trim()
        asked.answer.complete(if (text.isEmpty()) null else FilePath.of(if (text.startsWith("/")) text else "/$text"))
    }
    EditorPopup(onDismissRequest = { asked.answer.complete(null) }, alignment = Alignment.Center, focusable = true) {
        Column(Modifier.width(460.dp).background(Theme.colors.panel).padding(18.dp)) {
            Label(asked.title, style = Theme.type.heading)
            Spacer(Modifier.height(10.dp))
            TextInput(typed, onCommit = { typed = it }, Modifier.fillMaxWidth(), placeholder = "/name".loc, live = true)
            if (asked.choices.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(asked.choices) { choice ->
                        Label(
                            choice.text, Modifier.fillMaxWidth().clickable { typed = choice.text }.padding(vertical = 4.dp),
                            color = if (choice.text == typed) Theme.colors.accent else Theme.colors.text,
                        )
                    }
                }
            } else if (asked.action == "Open".loc) {
                Spacer(Modifier.height(8.dp))
                Label("No files here yet".loc, color = Theme.colors.textSecondary)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button("Cancel".loc) { asked.answer.complete(null) }
                Spacer(Modifier.width(8.dp))
                Button(asked.action, primary = true, enabled = typed.isNotBlank()) { answer() }
            }
        }
    }
}

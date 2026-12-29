package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.isycat.editormodule.app.appIconPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.isycat.compose.ditto.About
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Licence
import com.isycat.compose.ditto.Licences
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import toolkit.text.loc
import toolkit.ui.Icons
import toolkit.ui.OverWindow

/**
 * What [program] is ([EditorProgram.about]) over its window, its name, version and facts copied by a press; a link closes it and goes on.
 * The licences of what it holds take its place, and closing those closes it.
 */
@Suppress("DEPRECATION")
@Composable
internal fun AboutProgram(state: HostDocuments, program: EditorProgram) {
    val about = program.about ?: return
    val clipboard = LocalClipboardManager.current
    val facts = remember(about) { about.facts() }
    val scope = rememberCoroutineScope()
    var licences by remember { mutableStateOf<List<Licence>?>(null) }
    licences?.let {
        OverWindow { Licences(it, { state.aboutOpen = false }) }
        return
    }
    val own = about.licences?.let { read ->
        Ditto.words.licences to {
            scope.launch {
                try {
                    licences = read()
                } catch (stopped: CancellationException) {
                    throw stopped
                } catch (failure: Exception) {
                    state.aboutOpen = false
                    state.problem = "Could not read the licences: {why}".loc("why" to (failure.message ?: failure::class.simpleName.orEmpty()))
                    state.log.error(state.problem!!, failure)
                }
            }
            Unit
        }
    }
    OverWindow {
        About(
            program.name, about.line, about.version, programMark(program), onClose = { state.aboutOpen = false },
            onCopy = { clipboard.setText(AnnotatedString((listOf("${program.name} ${about.version}") + facts.map { (what, says) -> "$what: $says" }).joinToString("\n"))) },
            wordmark = about.wordmark, facts = facts,
            links = about.links.map { (words, go) ->
                words to {
                    state.aboutOpen = false
                    go()
                }
            } + listOfNotNull(own),
        )
    }
}

/** [program]'s mark: its own ([com.isycat.editormodule.host.ProgramAbout.mark]), else its icon in its accent. */
@Composable
internal fun programMark(program: EditorProgram): Painter = program.about?.mark?.invoke() ?: (program.icon ?: Icons.File).let { icon -> remember(icon, program.accent) { appIconPainter(icon, program.accent) } }

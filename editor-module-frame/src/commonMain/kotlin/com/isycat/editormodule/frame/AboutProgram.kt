package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.isycat.editormodule.app.appIconPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.isycat.compose.ditto.About
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import toolkit.ui.Icons
import toolkit.ui.OverWindow

/** What [program] is ([EditorProgram.about]) over its window, its name, version and facts copied by a press; a link closes it and goes on. */
@Suppress("DEPRECATION")
@Composable
internal fun AboutProgram(state: HostDocuments, program: EditorProgram) {
    val about = program.about ?: return
    val clipboard = LocalClipboardManager.current
    val facts = remember(about) { about.facts() }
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
            },
        )
    }
}

/** [program]'s mark: its own ([com.isycat.editormodule.host.ProgramAbout.mark]), else its icon in its accent. */
@Composable
internal fun programMark(program: EditorProgram): Painter = program.about?.mark?.invoke() ?: (program.icon ?: Icons.File).let { icon -> remember(icon, program.accent) { appIconPainter(icon, program.accent) } }

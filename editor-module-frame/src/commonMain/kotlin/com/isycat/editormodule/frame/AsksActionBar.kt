package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ActionBar
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.FirstRun
import com.isycat.compose.ditto.Tool
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import toolkit.ui.OverWindow

/** How many buttons the person wants, asked once, the first time a [program] with an action bar opens ([EditorProgram.actionBar]). */
@Composable
internal fun AsksActionBar(state: HostDocuments, program: EditorProgram) {
    val piece = program.actionBar ?: return
    val settings = state.settings.interfaceSettings
    if (!settings.asksActionBar) return
    OverWindow { FirstRun(settings::chooseActionBar, chosen = settings.actionBar, slick = { Piece(piece.slick) }, clicky = { Piece(piece.clicky) }) }
}

/** The bar as it stands in the program's view, at the foot of its card. */
@Composable
internal fun Piece(groups: List<List<Tool>>) = ActionBar(groups, remember { BarPlace("Free|0|9999") }, margins = PaddingValues(0.dp))

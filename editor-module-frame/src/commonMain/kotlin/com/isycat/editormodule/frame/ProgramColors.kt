package com.isycat.editormodule.frame

import androidx.compose.runtime.ProvidedValue
import com.isycat.editormodule.host.EditorProgram
import toolkit.ui.LocalColors

/**
 * What a frame provides around all its windows for [program]'s look: its own [EditorProgram.colors] over the host's
 * base, which every window, popup, menu and dialog the theme draws keeps; nothing where it has none, so the colours
 * provided around the frame hold.
 */
internal fun programColors(program: EditorProgram): Array<ProvidedValue<*>> =
    program.colors?.let { arrayOf(LocalColors provides it) } ?: emptyArray()

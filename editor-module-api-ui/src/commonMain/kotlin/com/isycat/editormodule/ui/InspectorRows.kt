package com.isycat.editormodule.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.Separator
import toolkit.ui.Shape
import toolkit.ui.Theme

/**
 * The inspector's own rows besides its fields, as the editor's inspector and every module's inspector rows use them, so
 * one kind's rows look as another's: a heading over a group, a warning, a quiet hint.
 */

/** A heading over a few rows, with a rule to the row's end, as a component's groups have. */
@Composable
fun InspectorHeading(name: String) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(name, style = Theme.type.small.copy(fontWeight = FontWeight.SemiBold), color = Theme.colors.textSecondary)
        Spacer(Modifier.width(8.dp))
        Separator(Modifier.weight(1f))
    }
}

/** Something wrong with what the rows show, in the warning colour: what does not read, or does not compile. */
@Composable
fun Notice(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(Shape).background(Theme.colors.warning.copy(alpha = 0.1f))
            .border(1.dp, Theme.colors.warning.copy(alpha = 0.4f), Shape).padding(8.dp),
    ) {
        Icon(Icons.Warning, tint = Theme.colors.warning, size = 14.dp)
        Spacer(Modifier.width(8.dp))
        Label(text, style = Theme.type.small, color = Theme.colors.text, maxLines = 6)
    }
}

/** A line saying what a group of rows does, quietly. */
@Composable
fun Hint(text: String) {
    Label(text, Modifier.padding(vertical = 3.dp), style = Theme.type.small, color = Theme.colors.textMuted, maxLines = 3)
}

/** The accents of a vector's fields, x, y, z and w, as every editor colours them. */
val CHANNEL_ACCENTS: List<Color> = listOf(Color(0xFFE5534B), Color(0xFF57AB5A), Color(0xFF539BF5), Color(0xFF9BA3AD))

/**
 * A shader identifier as a reader names it: "baseColor" and "base_color" are "Base color", "color1" is "Color 1",
 * "Color1SaturationOffset" is "Color 1 saturation offset", "RVTContrast" is "RVT contrast" and "CB3AsEmissiveNoiseMask_"
 * is "CB 3 as emissive noise mask": words split where case or digits change, acronyms kept as they are written.
 */
fun humanised(identifier: String): String {
    val words = identifier
        .replace('_', ' ')
        .replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1 $2")
        .replace(Regex("([A-Za-z])([0-9])"), "$1 $2")
        .replace(Regex("([0-9])([A-Za-z])"), "$1 $2")
        .trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return identifier
    return words.mapIndexed { i, word ->
        when {
            word.length > 1 && word.all { it.isUpperCase() || it.isDigit() } -> word
            i == 0 -> word.replaceFirstChar(Char::uppercase)
            else -> word.lowercase()
        }
    }.joinToString(" ")
}

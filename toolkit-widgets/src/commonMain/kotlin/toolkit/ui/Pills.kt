package toolkit.ui

import com.isycat.compose.ditto.Chip
import com.isycat.compose.ditto.SwatchButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import toolkit.text.loc

/**
 * A named value entered once and then held whole, as a group a parameter is in: a chip, its [colour] a dot at its left,
 * its [text] whole, never typed over. A click on it [onClick]s; where it can be taken off, its x [onRemove]s it.
 * [selected] shows it as the one chosen among others. Where its colour can be chosen, its dot is a button that [onColour]s.
 */
@Composable
fun Pill(text: String, colour: Color, modifier: Modifier = Modifier, selected: Boolean = false, tip: String? = null, onRemove: (() -> Unit)? = null, onColour: (() -> Unit)? = null, onClick: (() -> Unit)? = null) =
    Tip(tip) { Chip(text, selected, { onClick?.invoke() }, modifier, dot = colour, onRemove = onRemove, onDot = onColour, dotName = "{name}'s colour".loc("name" to text)) }

/**
 * The colour a name is given until one is chosen for it: one of a set of colours apart from each other and from the
 * interface's own, picked by the name alone, so a group has the same colour wherever it shows, in every session.
 */
fun autoColour(name: String): Color {
    var hash = 0
    for (c in name.lowercase()) hash = hash * 31 + c.code
    return NAME_COLOURS[hash.mod(NAME_COLOURS.size)]
}

/** The colours [autoColour] picks among, and a person may pick a group's from. */
val NAME_COLOURS = listOf(
    Color(0xFFE88AC0), Color(0xFF7DD87D), Color(0xFF6FA8FF), Color(0xFFEFD36B),
    Color(0xFFE8A35A), Color(0xFFC49AF0), Color(0xFF5FD0C8), Color(0xFFF07878),
)

/**
 * The colours a named value can be given, as swatches, [chosen] ringed: [NAME_COLOURS] and Automatic, which gives it back
 * the colour its name picks ([autoColour]); [onChoose] takes the colour chosen, or null for Automatic.
 */
@Composable
fun NameColourChoice(name: String, chosen: Color?, onChoose: (Color?) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Pill("Automatic".loc, autoColour(name), selected = chosen == null, tip = "The colour its name picks".loc) { onChoose(null) }
        for (colour in NAME_COLOURS) ColourSwatch(colour, colour == chosen, hex(colour), Modifier.testTag("swatch ${hex(colour)}")) { onChoose(colour) }
    }
}

/** A colour to choose, a swatch in a 24 dp hit area: outlined while [chosen], with [tip] (its name, and keys where it has any) as its tooltip and its description. */
@Composable
fun ColourSwatch(colour: Color, chosen: Boolean, tip: String, modifier: Modifier = Modifier, onClick: () -> Unit) = SwatchButton(colour, chosen, onClick, tip, modifier)

/** [colour] as `#RRGGBB`. */
fun hex(colour: Color): String {
    val argb = colour.toArgb()
    return "#" + (argb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
}

/** A `#RRGGBB` colour, or null where [text] is not one. */
fun colourOfHex(text: String): Color? {
    if (text.length != 7 || text[0] != '#') return null
    val rgb = text.substring(1).toIntOrNull(16) ?: return null
    return Color(0xFF000000.toInt() or rgb)
}

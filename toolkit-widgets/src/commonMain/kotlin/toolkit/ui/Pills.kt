package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import toolkit.text.loc

/**
 * A named value entered once and then held whole, as a group a parameter is in: drawn as a pill, its [colour] a dot
 * at its left, its [text] whole, never typed over. A click on it [onClick]s; where it can be taken off, its x
 * [onRemove]s it. [selected] rings it, as the one chosen among others. Where its colour can be chosen, its dot is a
 * button that [onColour]s.
 */
@Composable
fun Pill(text: String, colour: Color, modifier: Modifier = Modifier, selected: Boolean = false, tip: String? = null, onRemove: (() -> Unit)? = null, onColour: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val colors = Theme.colors
    val shape = RoundedCornerShape(11.dp)
    val body: @Composable () -> Unit = {
        Row(
            modifier.height(22.dp).background(colour.copy(alpha = 0.16f), shape)
                .border(1.dp, if (selected) colour else colour.copy(alpha = 0.45f), shape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(start = 8.dp, end = if (onRemove != null) 2.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onColour != null) {
                Tip("{name}'s colour".loc("name" to text)) {
                    Box(Modifier.size(16.dp).clip(CircleShape).clickable(onClick = onColour).testTag("colour $text"), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(10.dp).background(colour, CircleShape).border(1.dp, colors.text.copy(alpha = 0.5f), CircleShape))
                    }
                }
                Spacer(Modifier.width(3.dp))
            } else {
                Box(Modifier.size(8.dp).background(colour, CircleShape))
                Spacer(Modifier.width(6.dp))
            }
            Label(text, color = colors.text, style = Theme.type.small, maxLines = 1)
            if (onRemove != null) {
                Spacer(Modifier.width(2.dp))
                IconButton(Icons.Close, "Take {name} off".loc("name" to text), size = 18.dp, iconSize = 10.dp, onClick = onRemove)
            }
        }
    }
    if (tip != null) Tip(tip) { body() } else body()
}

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
    val colors = Theme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Pill("Automatic".loc, autoColour(name), selected = chosen == null, tip = "The colour its name picks".loc) { onChoose(null) }
        for (colour in NAME_COLOURS) {
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.size(18.dp).clip(CircleShape).background(colour, CircleShape)
                    .border(2.dp, if (colour == chosen) colors.text else Color.Transparent, CircleShape)
                    .clickable { onChoose(colour) }.testTag("swatch ${hex(colour)}"),
            )
        }
    }
}

/**
 * A colour to choose, a disc in a 24 dp hit area: [chosen] ringed in the text colour, [tip] (its name, and keys where
 * it has any) as its tooltip and its description.
 */
@Composable
fun ColourSwatch(colour: Color, chosen: Boolean, tip: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Theme.colors
    Tip(tip, modifier) {
        Box(
            Modifier.size(24.dp).clickable(onClick = onClick).semantics { contentDescription = tip },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(16.dp).clip(CircleShape).background(colour, CircleShape)
                    .border(if (chosen) 2.dp else 1.dp, if (chosen) colors.text else colors.borderStrong, CircleShape),
            )
        }
    }
}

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

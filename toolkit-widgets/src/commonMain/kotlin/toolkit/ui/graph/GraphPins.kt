@file:Suppress("DEPRECATION")

package toolkit.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Label
import toolkit.ui.Shape
import toolkit.ui.Theme
import toolkit.ui.Tip

/**
 * What flows along a link in any node editor: the one thing a socket's and a link's colour and shape say, so the sound
 * graph, the material graph and every graph after it read alike. Sound is a disc, numbers diamonds (a value, then two, three and four together each in a colour of their own), an image a disc
 * in its own colour; the editor's key ([PinKey]) names the kinds the editor draws.
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
enum class PinKind(val word: SourceText, val explains: SourceText, val colour: Color, val disc: Boolean) {
    Sound("sound", "Sound: what is heard. Sources make it, effects change it, the output plays it.", Color(0xFF6FCF97), true),
    Value(
        "value", "Value: one number, which may move as it plays: an envelope, a random number, a parameter. Linked into an input, it sets it.",
        Color(0xFFF2C14E), false,
    ),
    Vector2("vec2", "Vec2: two numbers together, a position on a surface or a size.", Color(0xFF5FD3C4), false),
    Vector3("vec3", "Vec3: three numbers together, a position, a direction or a colour.", Color(0xFFB38CF0), false),
    Vector4("vec4", "Vec4: four numbers together, a colour with its opacity or a rotation.", Color(0xFFE88AC0), false),
    Image("image", "Image: a texture a graph samples.", Color(0xFF6FA8FF), true),
}

/** A socket of [kind]: a disc or a diamond by what flows through it, [fill]ed with an [edge] round it. */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
fun DrawScope.pinSocket(kind: PinKind, centre: Offset, radius: Float, fill: Color, edge: Color, edgeWidth: Float) {
    if (kind.disc) {
        drawCircle(fill, radius, centre)
        drawCircle(edge, radius - edgeWidth / 2, centre, style = Stroke(edgeWidth))
        return
    }
    val r = radius * 1.12f
    val path = Path().apply {
        moveTo(centre.x, centre.y - r)
        lineTo(centre.x + r, centre.y)
        lineTo(centre.x, centre.y + r)
        lineTo(centre.x - r, centre.y)
        close()
    }
    drawPath(path, fill)
    drawPath(path, edge, style = Stroke(edgeWidth))
}

/** What flows, drawn small: a socket's shape in its colour, as the key shows a kind. */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun PinMark(kind: PinKind, size: Dp = 9.dp) {
    Canvas(Modifier.size(size)) { pinSocket(kind, center, this.size.minDimension / 2 - 1f, kind.colour, kind.colour, 1f) }
}

/**
 * The canvas's foot: the key to what its sockets and links mean, there always, so no colour or shape on the canvas
 * goes unexplained. It says nothing of how to use the canvas (UX F12).
 */
@Deprecated("compose-lib-ditto's NodeGraph draws and moves a whole graph (com.isycat.compose.ditto.NodeGraph); this goes in a later version")
@Composable
fun PinKey(kinds: List<PinKind>, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    Row(
        modifier.padding(8.dp).clip(Shape).background(colors.panel.copy(alpha = 0.92f)).border(1.dp, colors.border, Shape).padding(horizontal = 9.dp, vertical = 5.dp).testTag("key"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (kind in kinds) {
            Tip(kind.explains.loc) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PinMark(kind)
                    Spacer(Modifier.width(5.dp))
                    Label(kind.word.loc, color = colors.textSecondary, style = Theme.type.small)
                }
            }
        }
    }
}

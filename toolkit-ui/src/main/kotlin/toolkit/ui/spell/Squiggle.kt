package toolkit.ui.spell

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/** A wavy line from [x0] to [x1] at [y], as a code view underlines what a compiler or a spell checker marks. */
fun DrawScope.squiggle(colour: Color, x0: Float, x1: Float, y: Float, density: Float) {
    val step = 2f * density
    val height = 1.2f * density
    val path = Path().apply {
        moveTo(x0, y)
        var x = x0
        var up = true
        while (x < x1) {
            x = minOf(x + step, x1)
            lineTo(x, if (up) y - height else y)
            up = !up
        }
    }
    drawPath(path, colour, style = Stroke(width = maxOf(1f, density)))
}

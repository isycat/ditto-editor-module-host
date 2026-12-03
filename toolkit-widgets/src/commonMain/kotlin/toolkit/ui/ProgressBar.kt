package toolkit.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** A thin bar filled to [fraction], or, where how far is not known (null), a band sweeping along it. */
@Composable
fun ProgressBar(fraction: Float?, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    BoxWithConstraints(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.field)) {
        if (fraction != null) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(colors.accent))
        } else {
            val sweep = rememberInfiniteTransition()
            val at by sweep.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)))
            val band = maxWidth * 0.3f
            Box(Modifier.fillMaxHeight().width(band).offset(x = (maxWidth + band) * at - band).background(colors.accent))
        }
    }
}

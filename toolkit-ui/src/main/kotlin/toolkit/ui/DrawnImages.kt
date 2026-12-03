package toolkit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.awt.image.BufferedImage

/**
 * The program's own icon, which a window's title bar shows where the window names none of its own: given by the
 * program as it starts its interface (a product's logo, [drawnIcon]); none where it gives none.
 */
val LocalAppIcon = staticCompositionLocalOf<Painter?> { null }

/** An image [draw] makes at a size in pixels (a logo, an app's mark), drawn at [size] for the screen's density. */
@Composable
fun DrawnImage(draw: (Int) -> BufferedImage, size: Dp, description: String?, modifier: Modifier = Modifier) {
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(draw, pixels) { draw(maxOf(pixels, 1)).toComposeImageBitmap() }
    Image(bitmap, description, modifier.size(size))
}

/** A window icon [draw] makes, sharp at the sizes window managers ask for. */
@Composable
fun drawnIcon(draw: (Int) -> BufferedImage): Painter = remember(draw) { BitmapPainter(draw(256).toComposeImageBitmap()) }

package toolkit.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * The program's own icon, which a window's title bar shows where the window names none of its own: given by the
 * program as it starts its interface (a product's logo, [drawnIcon]); none where it gives none.
 */
val LocalAppIcon = staticCompositionLocalOf<Painter?> { null }

/** An image [draw] makes at a size in pixels (a logo, an app's mark), drawn at [size] for the screen's density. */
@Composable
fun DrawnImage(draw: (Int) -> BufferedImage, size: Dp, description: String?, modifier: Modifier = Modifier) {
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(draw, pixels) { draw(maxOf(pixels, 1)).toImageBitmap() }
    Image(bitmap, description, modifier.size(size))
}

/** A window icon [draw] makes, sharp at the sizes window managers ask for. */
@Composable
fun drawnIcon(draw: (Int) -> BufferedImage): Painter = remember(draw) { BitmapPainter(draw(256).toImageBitmap()) }

/**
 * The image as Compose's [toComposeImageBitmap] makes it, the same bytes: for an image of unpremultiplied 8-bit ARGB
 * ints, as drawn images are, its pixels are copied whole, as Compose's own reads them one by one through the image's
 * colour model (a 256-pixel icon took about 40 ms of a start's interface thread so); for any other kind, Compose's.
 */
internal fun BufferedImage.toImageBitmap(): ImageBitmap {
    val packed = raster.sampleModel as? java.awt.image.SinglePixelPackedSampleModel
    // Whole only where the ints are the image's alone, row after row (not a part of a larger image's).
    if (type != BufferedImage.TYPE_INT_ARGB || packed == null || packed.scanlineStride != width || raster.sampleModelTranslateX != 0 ||
        raster.sampleModelTranslateY != 0 || raster.dataBuffer.offset != 0) return toComposeImageBitmap()
    val pixels = (raster.dataBuffer as DataBufferInt).data
    // ARGB in an int is, in little-endian bytes, the B, G, R and A that Skia's N32 holds and Compose writes.
    val bytes = ByteArray(width * height * 4)
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(pixels, 0, width * height)
    val bitmap = Bitmap()
    bitmap.allocPixels(ImageInfo.makeS32(width, height, ColorAlphaType.UNPREMUL))
    bitmap.installPixels(bytes)
    return bitmap.asComposeImageBitmap()
}

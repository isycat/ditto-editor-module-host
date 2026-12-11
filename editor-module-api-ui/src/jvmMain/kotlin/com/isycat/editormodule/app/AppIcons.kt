package com.isycat.editormodule.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import java.awt.image.BufferedImage

/** An app's window icon ([appIconPainter]), kept across recompositions. */
@Composable
fun appIcon(icon: ImageVector, tint: Color): Painter = remember(icon, tint) { appIconPainter(icon, tint) }

/** An app's icon as images, for its launcher. */
object AppIcons {
    /** [icon] in [tint] drawn as its window wears it ([appIcon]), [size] pixels square, clear round its glyph. */
    fun render(icon: ImageVector, size: Int, tint: Color): BufferedImage {
        val scene = ImageComposeScene(size, size) { Image(appIcon(icon, tint), contentDescription = null, Modifier.fillMaxSize()) }
        try {
            return scene.render().toComposeImageBitmap().toAwtImage()
        } finally {
            scene.close()
        }
    }
}

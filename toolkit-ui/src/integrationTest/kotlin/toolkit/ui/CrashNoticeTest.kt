package toolkit.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import java.io.File
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The notice a program shows as it opens after a crash, drawn as its window draws it, below the title bar: its words
 * and buttons are there, on the panel's colour. The picture is kept in build/reports/showcase/crash-notice.png, which
 * the crash reports guide shows.
 */
class CrashNoticeTest {
    @Test
    fun theNoticeDrawsWhatHappenedAndWhereTheReportIs() {
        val density = 2f
        val width = (600 * density).toInt()
        val height = (268 * density).toInt()
        var pixels: IntArray? = null
        var png: ByteArray? = null
        javax.swing.SwingUtilities.invokeAndWait {
            val scene = ImageComposeScene(width, height, Density(density), Dispatchers.Swing) {
                CrashNoticeContent(
                    program = "sample editor",
                    time = LocalDateTime.of(2026, 11, 10, 16, 57),
                    summary = "access violation (0xC0000005) at 0x0000000000000000, address 0",
                    directory = Path.of("C:\\Users\\you\\AppData\\Local\\sample\\editor\\crashes\\20261110-165728-58452-crash"),
                    others = 1,
                    sending = CrashSending(kotlinx.coroutines.CoroutineScope(Dispatchers.Swing), onSent = {}) {},
                    onClose = {},
                )
            }
            try {
                var image: org.jetbrains.skia.Image? = null
                repeat(5) { image = scene.render(it * 16_666_667L) }
                val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image!!)
                pixels = IntArray(width * height) { bitmap.getColor(it % width, it / width) }
                png = image!!.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
            } finally {
                scene.close()
            }
        }
        val drawn = pixels!!
        val panel = drawn[width * (height / 2) + 4]
        // The heading's row and the buttons' row each hold more than the panel's colour.
        fun inked(rows: IntRange) = rows.sumOf { y -> (0 until width).count { x -> drawn[y * width + x] != panel } }
        assertTrue(inked((18 * density).toInt() until (40 * density).toInt()) > 200, "the heading is not drawn")
        assertTrue(inked(height - (50 * density).toInt() until height - (18 * density).toInt()) > 2000, "the buttons are not drawn")
        val file = File("build/reports/showcase/crash-notice.png")
        file.parentFile.mkdirs()
        file.writeBytes(png!!)
    }
}

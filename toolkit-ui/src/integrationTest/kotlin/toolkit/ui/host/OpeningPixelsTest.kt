package toolkit.ui.host

import org.junit.Assume
import java.awt.Color
import java.awt.EventQueue
import javax.swing.JFrame
import kotlin.test.Test
import kotlin.test.assertTrue

/** Each window's opening read as the system shows it: a white window reads light from its first read, a dark one never. */
class OpeningPixelsTest {
    private fun open(title: String, colour: Color): JFrame {
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame(title).apply {
                // No frame: a window manager's title bar, light on some desktops, is not the window's own.
                isUndecorated = true
                background = colour
                contentPane.background = colour
                setSize(320, 240)
                isVisible = true
            }
        }
        return frame
    }

    @Test
    fun aWhiteWindowReadsLightAsItOpensAndADarkOneNever() {
        val linux = System.getProperty("os.name").orEmpty().startsWith("Linux") && System.getenv("DISPLAY") != null
        Assume.assumeTrue("a display whose windows are read", linux && X11WindowPixels.available || System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val pictures = java.nio.file.Files.createTempDirectory("opening-pixels")
        OpeningPixels.watch(pictures)
        val white = open("white opening", Color.WHITE)
        val dark = open("dark opening", java.awt.Color(0x14, 0x15, 0x1A))
        Thread.sleep(OpeningPixels.FOR_MS + 500)
        EventQueue.invokeAndWait { white.dispose(); dark.dispose() }
        val lines = OpeningPixels.lines()
        fun lightest(title: String): Double {
            val line = lines.single { it.startsWith("$title:") }
            assertTrue(" reads in " in line, line)
            return Regex("the lightest ([0-9.]+)% light").find(line)!!.groupValues[1].toDouble()
        }
        assertTrue(lightest("white opening") > 90, lines.joinToString())
        assertTrue(lightest("dark opening") < 1, "${lines.joinToString()}; reads kept in $pictures")
    }
}

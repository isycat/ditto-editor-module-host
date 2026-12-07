package toolkit.ui

import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The opening card's bar shares itself between its steps as the last start took them, evenly on a first start or when
 * the kept timings do not name every step; and its face is laid out as cardSTUDIO's splash, clear outside its round
 * corners, the bar filled in the accent as far as it has come.
 */
class OpeningCardTest {
    /** A product's mark: a square in its colour, on no background. */
    private fun mark(size: Int) = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB).apply {
        createGraphics().run {
            color = ACCENT
            fillRect(size / 4, size / 4, size / 2, size / 2)
            dispose()
        }
    }

    private val ACCENT = java.awt.Color(0x90, 0x85, 0xE9)
    private val LOOK = OpeningCard.mark(ACCENT)

    private val steps = listOf("Reading the project", "Indexing assets", "Starting", "Opening the window")

    @Test
    fun aFirstStartSharesTheBarEvenly() {
        assertEquals(null, OpeningCard.expected(steps, null))
        val missing = Files.createTempDirectory("opening").resolve("opening-times.txt")
        assertEquals(null, OpeningCard.expected(steps, missing))
        assertContentEquals(DoubleArray(4) { 0.25 }, OpeningCard.shares(4, null))
    }

    @Test
    fun theLastStartsTimingsShareTheBar() {
        val file = Files.createTempDirectory("opening").resolve("opening-times.txt")
        file.writeText("Reading the project\t100\nIndexing assets\t300\nStarting\t400\nOpening the window\t200\n")
        assertContentEquals(longArrayOf(100, 300, 400, 200), OpeningCard.expected(steps, file))
        assertContentEquals(doubleArrayOf(0.1, 0.3, 0.4, 0.2), OpeningCard.shares(4, OpeningCard.expected(steps, file)))
    }

    @Test
    fun timingsThatMissAStepOrAreBrokenAreNotUsed() {
        val file = Files.createTempDirectory("opening").resolve("opening-times.txt")
        file.writeText("Reading the project\t100\nIndexing assets\t300\n")
        assertEquals(null, OpeningCard.expected(steps, file))
        file.writeText("Reading the project\tlong\nIndexing assets\t300\nStarting\t400\nOpening the window\t200\n")
        assertEquals(null, OpeningCard.expected(steps, file))
    }

    @Test
    fun theFaceIsClearOutsideItsCornersAndFillsTheBarInTheAccent() {
        val image = OpeningCard.image("acme plants", mark(96), "Indexing assets", 0.5f, LOOK)
        assertEquals(OpeningCard.WIDTH, image.width)
        assertEquals(OpeningCard.HEIGHT, image.height)
        assertEquals(0, image.getRGB(0, 0) ushr 24, "clear at the corner")
        assertEquals(0xFF, image.getRGB(OpeningCard.WIDTH / 2, 8) ushr 24, "opaque inside")
        // The icon sits on a tile of its own: the 96-pixel square from the margin, centred over the status strip.
        val tileTop = (OpeningCard.HEIGHT - 64 - 96) / 2
        assertTrue(image.getRGB(32 + 48, tileTop + 3) != image.getRGB(20, tileTop + 3), "the icon's tile")
        assertEquals(image.getRGB(20, tileTop + 3), image.getRGB(33, tileTop + 1), "the tile's corners are round")
        // The bar: 4 pixels tall, 40 below the status strip's top, from the margin to the margin.
        val y = OpeningCard.HEIGHT - 64 + 40 + 2
        val accent = ACCENT.rgb and 0xFFFFFF
        val left = 32 + 10
        val right = OpeningCard.WIDTH - 32 - 10
        val half = 32 + (OpeningCard.WIDTH - 64) / 2
        assertEquals(accent, image.getRGB(left, y) and 0xFFFFFF, "filled at its start")
        assertEquals(accent, image.getRGB(half - 4, y) and 0xFFFFFF, "filled up to half")
        assertTrue(image.getRGB(right, y) and 0xFFFFFF != accent, "the track beyond")
        // The name's second word is drawn in the accent.
        val accentPixels = (130 until OpeningCard.WIDTH).sumOf { x -> (40 until 150).count { image.getRGB(x, it) and 0xFFFFFF == accent } }
        assertTrue(accentPixels > 200, "\"plants\" in the accent: $accentPixels pixels")
    }

    @Test
    fun anAppsCardDrawsItsBarInTheAppsOwnAccent() {
        val green = androidx.compose.ui.graphics.Color(0xFF7FC97A)
        val image = OpeningCard.image("acme plants", mark(96), "Indexing assets", 0.5f, OpeningCard.app(green))
        val y = OpeningCard.HEIGHT - 64 + 40 + 2
        assertEquals(0x7FC97A, image.getRGB(32 + 10, y) and 0xFFFFFF, "the bar in the app's accent")
        val tileTop = (OpeningCard.HEIGHT - 64 - 96) / 2
        assertEquals(0x14151A, image.getRGB(32 + 48, tileTop + 3) and 0xFFFFFF, "its icon on the apps' tile")
    }

    @Test
    fun theLaunchersSplashIsTheCardAsItFirstShowsAtEachScale() {
        val directory = Files.createTempDirectory("splash")
        try {
            OpeningCard.writeSplash(directory, "acme plants", mark(256), "Reading the project", LOOK, listOf("--smoke"), "--off-screen")
            val lines = Files.readAllLines(directory.resolve("splash.txt"))
            assertEquals(listOf("card 480 260", "quiet --smoke", "off-screen --off-screen"), lines.take(3))
            val images = lines.drop(3).map { it.split(' ') }
            assertEquals(OpeningCard.SPLASH_SCALES, images.map { it[1].toInt() })
            for (image in images) {
                val scale = image[1].toInt() / 100.0
                val (width, height, barX, barY, barW, barH) = image.subList(2, 8).map(String::toInt)
                val empty = javax.imageio.ImageIO.read(directory.resolve(image[8]).toFile())
                val full = javax.imageio.ImageIO.read(directory.resolve(image[9]).toFile())
                assertEquals(width to height, empty.width to empty.height)
                assertEquals(width to height, full.width to full.height)
                // The card at that scale, as the card draws itself there.
                val drawn = OpeningCard.image("acme plants", mark(256), "Reading the project", 0f, LOOK, scale = scale)
                assertEquals(width to height, drawn.width to drawn.height)
                // Full and empty differ only on the bar's track, all along it.
                for (x in 0 until width) for (y in 0 until height) {
                    if (empty.getRGB(x, y) != full.getRGB(x, y)) assertTrue(x in barX until barX + barW && y in barY until barY + barH, "($x, $y) at ${image[1]} %")
                }
                assertTrue(empty.getRGB(barX + barW / 2, barY + barH / 2) != full.getRGB(barX + barW / 2, barY + barH / 2))
                assertTrue(empty.getRGB(barX + barW - 1 - barH, barY + barH / 2) != full.getRGB(barX + barW - 1 - barH, barY + barH / 2))
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private operator fun <T> List<T>.component6(): T = this[5]
}

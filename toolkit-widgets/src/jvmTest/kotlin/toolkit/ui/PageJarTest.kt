package toolkit.ui

import java.awt.Font
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertNotNull

/** The jars a program's page build takes beside the wasm library: what the page fetches, and the runner of its scroll check. */
class PageJarTest {
    @Test
    fun thePageJarHoldsEveryFontThePageFetchesAndItsLicence() = ZipFile(jar("toolkit.page")).use { page ->
        for (path in PageFonts.ditto.values) page.font(path)
        page.font(PageFonts.SYMBOLS)
        for (licence in listOf("ditto-fonts/RobotoFlex.LICENSE.txt", "ditto-fonts/JetBrainsMono.LICENSE.txt", "ditto-fonts/SourceCodePro.LICENSE.txt", "fonts/Toolkit-Symbols-LICENSE.txt")) assertNotNull(page.getEntry(licence), "$licence is not in the page jar")
    }

    @Test
    fun thePageCheckJarHoldsTheScrollRunner() = ZipFile(jar("toolkit.pageCheck")).use { check ->
        assertNotNull(check.getEntry("scroll.cjs"))
        Unit
    }

    private fun jar(property: String) = File(System.getProperty(property))

    private fun ZipFile.font(path: String): Font {
        val entry = assertNotNull(getEntry(path), "$path, which the page fetches, is not in the page jar")
        return getInputStream(entry).use { Font.createFont(Font.TRUETYPE_FONT, it) }
    }
}

package toolkit.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The interface's signs come from Toolkit Symbols on the desktop, whatever font the text is in, as on a page: set as
 * Compose sets the desktop's text, with Skia's own fonts and the system's.
 */
class SymbolFontTest {
    private val fonts = createFontFamilyResolver()
    private val signs = assertNotNull(symbolFamily, "toolkit-symbols.ttf is not on the classpath")

    @Test
    fun theFontHoldsEverySign() {
        val font = EditorType::class.java.getResourceAsStream("/fonts/toolkit-symbols.ttf")!!.use {
            java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, it)
        }
        val missing = SIGNS.filterNot { font.canDisplay(it) }
        assertTrue(missing.isEmpty(), "Toolkit Symbols lacks: $missing")
    }

    /**
     * Each sign, among letters, in a font with signs of its own (DejaVu Sans Mono's, each a column wide; Segoe UI's on
     * Windows): as wide as Toolkit Symbols draws it, beside letters as wide as the text's font draws them, so drawn
     * from Toolkit Symbols. The interface's own font is checked so as well.
     */
    @Test
    fun eachSignIsDrawnFromToolkitSymbols() {
        val mono = MONO.map(::File).firstOrNull { it.isFile }?.let { FontFamily(Font(it)) }
        for (family in listOfNotNull(interfaceFamily, mono)) for (sign in SIGNS) {
            val text = "ab${sign}cd"
            val expected = width("abcd", family) + width(sign.toString(), signs)
            assertEquals(expected, width(signed(text)!!, family), 1.5f, "'$sign' in $family is not drawn from Toolkit Symbols")
        }
        // It can tell: the mono font's own arrow is another width, so a sign drawn from it fails the check above.
        if (mono != null) assertNotEquals(width("→", signs), width("→", mono), 1.5f)
    }

    @Test
    fun textWithoutSignsIsLeftAsItIs() = assertEquals(null, signed("Save as… Ctrl+S"))

    // Each width as Compose gives it, rounded up to a whole pixel: at this size a sign drawn from another font is many off.
    private fun width(text: String, family: FontFamily) = width(AnnotatedString(text), family)

    private fun width(text: AnnotatedString, family: FontFamily): Float = Paragraph(
        text = text.text, style = TextStyle(fontFamily = family, fontSize = 200.sp), spanStyles = text.spanStyles,
        constraints = Constraints(), density = Density(1f), fontFamilyResolver = fonts,
    ).maxIntrinsicWidth

    private companion object {
        /** Where a system keeps DejaVu Sans Mono: on this one's Linux, and the others' where installed. */
        val MONO = listOf("/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf", "/usr/share/fonts/dejavu/DejaVuSansMono.ttf", "C:/Windows/Fonts/DejaVuSansMono.ttf")
    }
}

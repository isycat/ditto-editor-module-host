package toolkit.ui

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages

/** A number reads and is typed with the decimal mark of the language in use (CLDR's): "0,5" in German. */
class NumbersInLanguageTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    @Test
    fun aNumberReadsAndIsTypedWithTheLanguagesDecimalMark() {
        assertEquals("0.5", formatNumber(0.5))
        Languages.current = Catalog.of("de", emptyList())
        assertEquals("0,5", formatNumber(0.5))
        assertEquals("-12,25", formatNumber(-12.25))
        assertEquals("400", formatNumber(400.0))
        assertEquals(0.5, parseNumber("0,5"))
        // A point typed on any keyboard reads as the decimal mark too.
        assertEquals(1.5, parseNumber("1.5"))
    }

    @Test
    fun aNumberLookedAtHasItsThousandsApartAndReadsBack() {
        val thin = "\u2009"
        for ((value, reads) in listOf(0.5 to "0.5", 999.0 to "999", 1284.0 to "1${thin}284", -10000.0 to "-10${thin}000", 1482.6 to "1${thin}482.6", 170265.0 to "170${thin}265")) {
            assertEquals(reads, readableNumber(value))
            assertEquals(value, parseNumber(reads))
            assertEquals(value, parseNumber(formatNumber(value)))
        }
        Languages.current = Catalog.of("de", emptyList())
        assertEquals("10${thin}000,25", readableNumber(10000.25))
        assertEquals(10000.25, parseNumber("10 000,25"))
        assertEquals(null, parseNumber("1 2"))
    }
}

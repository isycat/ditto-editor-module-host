package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertContentEquals

/** Bytes cross between the page and Kotlin through the module's memory as they are, over more than one stretch. */
class WebBytesTest {
    @Test
    fun bytesComeBackFromThePageAsTheyWere() {
        val bytes = ByteArray(200_001) { (it * 31 + it / 251).toByte() }
        assertContentEquals(bytes, WebBytes.toKotlin(WebBytes.toPage(bytes)))
    }

    @Test
    fun aPartOfTheBytesLandsWhereItIsPut() {
        val page = WebBytes.ofSize(8)
        WebBytes.put(byteArrayOf(1, 2, 3, 4), 1, page, 5, 2)
        val back = ByteArray(4)
        WebBytes.take(page, 4, back, 0, 4)
        assertContentEquals(byteArrayOf(0, 2, 3, 0), back)
    }
}

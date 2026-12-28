package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.isycat.compose.ditto.MenuItem as DittoMenuItem

class MenuEntriesTest {
    /** The check has a place of its own at the right, so the chosen row's icon is told as the others' are (EDITOR-ALIGN-23). */
    @Test
    fun aCheckedEntryKeepsItsIcon() {
        val entries = listOf(false, true).map { MenuItem("Bitmaps", icon = Icons.File, checked = it) {} }.inDitto(null).map { it as DittoMenuItem }
        assertEquals(listOf(Icons.File, Icons.File), entries.map { it.icon })
        assertTrue(entries.last().checked)
    }
}

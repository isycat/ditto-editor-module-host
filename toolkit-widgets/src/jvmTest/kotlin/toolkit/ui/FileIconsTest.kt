package toolkit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.SearchItem
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Quick search's icon and colour for a file are the program's for its kind, else the icon what found it gave ([FileIcons]). */
class FileIconsTest {
    @AfterTest
    fun plainAgain() {
        FileIcons.of = { null }
    }

    private fun row(file: String?): SearchItem = SearchResult("Found", "", SearchKind.ASSET, Icons.File, file = file?.let { FilePath.of(it) }) {}.inDitto(null)

    private fun assertShown(icon: ImageVector, color: Color, file: String?) {
        val row = row(file)
        assertEquals(icon to color, row.icon to row.iconColor)
    }

    @Test
    fun aFilesIconAndColourAreTheProgramsForItsKind() {
        assertShown(Icons.File, Color.Unspecified, "/notes/list.md")
        FileIcons.of = { file ->
            when (file.name.substringAfterLast('.')) {
                "md" -> FileIcon(Icons.Rename, Color.Cyan)
                "log" -> FileIcon(Icons.Rename)
                else -> null
            }
        }
        assertShown(Icons.Rename, Color.Cyan, "/notes/list.md")
        assertShown(Icons.Rename, Color.Unspecified, "/notes/list.log")
        assertShown(Icons.File, Color.Unspecified, "/notes/list.txt")
        assertShown(Icons.File, Color.Unspecified, null)
    }
}

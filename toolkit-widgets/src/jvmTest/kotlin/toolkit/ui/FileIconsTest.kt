package toolkit.ui

import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.files.FilePath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Quick search's icon for a file is the program's for its kind, else what found it gave ([FileIcons]). */
class FileIconsTest {
    @AfterTest
    fun plainAgain() {
        FileIcons.of = { null }
    }

    private fun icon(file: String?): ImageVector? = SearchResult("Found", "", SearchKind.ASSET, Icons.File, file = file?.let { FilePath.of(it) }) {}.inDitto(null).icon

    @Test
    fun aFilesIconIsTheProgramsForItsKind() {
        assertEquals(Icons.File, icon("/notes/list.md"))
        FileIcons.of = { file -> Icons.Rename.takeIf { file.name.endsWith(".md") } }
        assertEquals(Icons.Rename, icon("/notes/list.md"))
        assertEquals(Icons.File, icon("/notes/list.txt"))
        assertEquals(Icons.File, icon(null))
    }
}

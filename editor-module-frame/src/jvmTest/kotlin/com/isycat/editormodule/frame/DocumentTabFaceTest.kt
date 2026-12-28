package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.host.EditorProgram
import androidx.compose.ui.graphics.Color
import toolkit.files.FilePath
import toolkit.ui.FileIcon
import toolkit.ui.FileIcons
import toolkit.ui.Icons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** A document's tab shows its own icon and tip, else what the program knows of its file, else the program's icon. */
class DocumentTabFaceTest {
    private class Plain(
        override val icon: androidx.compose.ui.graphics.vector.ImageVector? = null, override val tip: String? = null, override val iconAlone: Boolean = false,
        override val file: FilePath? = null,
    ) : EditorDocument {
        override val title = "Tree.plant"
        override val dirty = false
        override val undo = null
        override suspend fun saveAndWait() = com.isycat.editormodule.extension.SaveOutcome.Saved

        @Composable
        override fun Content(modifier: Modifier) {}
    }

    private val knowing = EditorProgram(
        "game", "Game", documentIcon = { Icons.Move }, documentTip = { "assets/plants/${it.title}" }, start = {},
    )

    @Test
    fun theProgramNamesAnIconAndTipForADocumentWithout() {
        assertSame(Icons.Move, tabIcon(knowing, Plain()))
        assertEquals("assets/plants/Tree.plant", tabTip(knowing, Plain()))
    }

    @Test
    fun aDocumentsOwnIconAndTipCome() {
        assertSame(Icons.Close, tabIcon(knowing, Plain(Icons.Close, "its own")))
        assertEquals("its own", tabTip(knowing, Plain(Icons.Close, "its own")))
    }

    @Test
    fun itsIconStandsAloneOnlyWhereItAsksAndHasOne() {
        val plain = EditorProgram("notes", "Notes", start = {})
        assertEquals(false, tabIconAlone(plain, Plain(Icons.Close)))
        assertEquals(true, tabIconAlone(plain, Plain(Icons.Close, iconAlone = true)))
        assertEquals(true, tabIconAlone(knowing, Plain(iconAlone = true)))
        assertEquals(false, tabIconAlone(plain, Plain(iconAlone = true)), "the program's own icon names no document")
    }

    @Test
    fun itsIconHasTheColourOfItsKindOfFile() {
        FileIcons.of = { file -> FileIcon(Icons.Code, Color.Magenta).takeIf { file.name.endsWith(".kt") } }
        try {
            val plain = EditorProgram("notes", "Notes", start = {})
            val code = FilePath.of("/work/Tree.kt")
            assertEquals(Color.Magenta, tabIconColor(plain, Plain(Icons.Close, file = code)))
            assertEquals(Color.Unspecified, tabIconColor(plain, Plain(Icons.Close, file = FilePath.of("/work/Tree.txt"))))
            assertEquals(Color.Unspecified, tabIconColor(plain, Plain(Icons.Close)), "no file")
            assertEquals(Color.Unspecified, tabIconColor(plain, Plain(Icons.Close, iconAlone = true, file = code)), "an icon alone is as the bar's others")
        } finally {
            FileIcons.of = { null }
        }
    }

    @Test
    fun elseTheProgramsIcon() {
        val plain = EditorProgram("notes", "Notes", start = {})
        assertSame(Icons.File, tabIcon(plain, Plain()))
        assertEquals(null, tabTip(plain, Plain()))
    }
}

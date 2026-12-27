package com.isycat.editormodule.frame

import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A gesture's keys stand in caps in the shortcuts window, and its words as they are. Caps in brackets here. */
class GesturePartsTest {
    private fun read(gesture: String, written: String = gesture) = gestureParts(gesture, written).joinToString(" ") { if (it.key) "[${it.text}]" else it.text }

    @AfterTest
    fun english() {
        Languages.current = English
    }

    @Test
    fun keysHaveCapsAndWordsDont() {
        assertEquals("[Ctrl] click, [Shift] click", read("Ctrl+click, Shift+click"))
        assertEquals("[Drag] from empty space", read("Drag from empty space"))
        assertEquals("[Q] [W] [E] [R]", read("Q W E R"))
        assertEquals("[Ctrl] [1] to [9]", read("Ctrl+1 to 9"))
        assertEquals("[Shift] , dragging the centre", read("Shift, dragging the centre"))
        assertEquals("Drop a file", read("Drop a file"))
    }

    @Test
    fun twoWordsAreOneKeyWhereTheyNameOne() {
        assertEquals("[Page Up] or [F2]", read("Page Up or F2"))
        assertEquals("[Right click]", read("Right click"))
        assertEquals("[Right drag] , [W] [A]", read("Right drag, W A"))
        assertEquals("[Right]", read("Right"))
    }

    @Test
    fun aMouseButtonAddedToAKeyIsOneCap() {
        assertEquals("[Ctrl] [Right click]", read("Ctrl+Right click"))
        assertEquals("[Ctrl] [Page Up]", read("Ctrl+Page Up"))
        assertEquals("[Shift] [Right] , [Left]", read("Shift+Right, Left"))
    }

    @Test
    fun theShippedGermanHasCapsWhereTheEnglishHas() {
        val file = checkNotNull(javaClass.classLoader.getResource("toolkit/text/de.ftl")).readText()
        Languages.current = Catalog.of("de", listOf(file)) { _, problem -> error(problem) }
        assertEquals("[Rechtsklick]", read("Rechtsklick", "Right click"))
        assertEquals("[Klick]", read("Klick", "Click"))
        assertEquals("[Rechts ziehen] , [W] [A]", read("Rechts ziehen, W A", "Right drag, W A"))
        assertEquals("[Strg] Klick, [Umschalt] Klick", read("Strg+Klick, Umschalt+Klick", "Ctrl+click, Shift+click"))
        assertEquals("[Strg] [Rechts ziehen]", read("Strg+Rechts ziehen", "Ctrl+Right drag"))
        assertEquals("Von leerer Fläche [ziehen]", read("Von leerer Fläche ziehen", "Drag from empty space"))
        assertEquals("Eine Datei ablegen", read("Eine Datei ablegen", "Drop a file"))
        assertEquals("[Bild auf] oder [F2]", read("Bild auf oder F2", "Page Up or F2"))
    }

    /** A gesture that is one cap in English is one whatever a program's translators call it, in a language the host has no words of. */
    @Test
    fun aLanguageTheHostDoesNotKnowHasTheSameCaps() {
        assertEquals("[Clic avec le bouton droit]", read("Clic avec le bouton droit", "Right click"))
        assertEquals("[右ドラッグ] 、 [W] [A]", read("右ドラッグ、W A", "Right drag, W A"))
        assertEquals("Déposer un fichier", read("Déposer un fichier", "Drop a file"))
    }
}

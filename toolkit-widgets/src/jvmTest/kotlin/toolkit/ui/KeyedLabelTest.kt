package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/** Where a sentence's keys are found ([keyedParts]). */
class KeyedLabelTest {
    @Test
    fun keysStandAmongTheWords() {
        assertEquals(
            listOf(KeyedPart(",", "Alt+Q"), KeyedPart("then"), KeyedPart("", "Enter"), KeyedPart("or"), KeyedPart("more")),
            keyedParts("Alt+Q, then Enter or more", listOf("Alt+Q", "Enter")),
        )
    }

    @Test
    fun aLetterInsideAWordIsNoKey() {
        assertEquals(listOf(KeyedPart("Press"), KeyedPart("", "P"), KeyedPart("twice")), keyedParts("Press P twice", listOf("P")))
        assertEquals(listOf(KeyedPart("Nothing"), KeyedPart("here")), keyedParts("Nothing here", listOf("P", "")))
    }

    @Test
    fun aLanguageWithoutSpacesHasItsKeysToo() {
        assertEquals(listOf(KeyedPart("、", "Ctrl+K"), KeyedPart("次")), keyedParts("Ctrl+K、次", listOf("Ctrl+K")))
    }
}

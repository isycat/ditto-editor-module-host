package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Language
import toolkit.text.Languages
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Rows' names have a quarter more room in German, at once as it is chosen, and in English what they always had (EDITOR-13). */
@OptIn(ExperimentalTestApi::class)
class RoomForWordsTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    @Test
    fun aRowsNameHasTheRoomItsLanguageNeeds() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column(Modifier.width(500.dp)) {
                    FieldRow("Name") { Box(Modifier.testTag("field").fillMaxWidth().fillMaxHeight()) }
                    PreferenceRow("Name", "", changed = false, defaultName = "", onReset = {}) { Box(Modifier.testTag("preference").fillMaxWidth().fillMaxHeight()) }
                    CompositionLocalProvider(LocalLabelColumn provides LabelColumn(90.dp, range = 72.dp..200.dp)) {
                        FieldRow("Name") { Box(Modifier.testTag("dragged").fillMaxWidth().fillMaxHeight()) }
                    }
                }
            }
        }
        fun shown(language: Language, field: Dp, preference: Dp) {
            Languages.current = language
            waitForIdle()
            // A panel's own column stays where the person dragged it, before its edge.
            for ((tag, start) in listOf("field" to field, "preference" to preference, "dragged" to 90.dp)) {
                val left = onNodeWithTag(tag).getUnclippedBoundsInRoot().left
                assertTrue(abs((left - start).value) < 0.6f, "$tag in $language starts at $left, not $start")
            }
        }
        shown(English, 96.dp, 214.dp)
        shown(Catalog.of("de", listOf("language-name = Deutsch\n")), 120.dp, 267.5.dp)
        shown(Catalog.of("ja", listOf("language-name = 日本語\n")), 96.dp, 214.dp)
        shown(English, 96.dp, 214.dp)
    }

    @Test
    fun aPreferenceThatWrapsHasItsWholeContent() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column(Modifier.width(500.dp).verticalScroll(rememberScrollState())) {
                    PreferenceRow("Name", "", changed = false, defaultName = "", onReset = {}, wraps = true) { Box(Modifier.testTag("tall").width(50.dp).height(60.dp)) }
                    PreferenceRow("Name", "", changed = false, defaultName = "", onReset = {}, wraps = true) { Box(Modifier.testTag("short").width(50.dp).height(10.dp)) }
                    PreferenceRow("Name", "", changed = false, defaultName = "", onReset = {}) { Box(Modifier.testTag("next").fillMaxWidth().height(Metrics.rowHeight)) }
                }
            }
        }
        assertEquals(60.dp, onNodeWithTag("tall").getUnclippedBoundsInRoot().height)
        assertEquals(60.dp + Metrics.rowHeight, onNodeWithTag("next").getUnclippedBoundsInRoot().top, "a row that wraps is no lower than any other")
    }
}

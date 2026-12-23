package toolkit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap
import kotlin.test.Test

/** The letters quick search found are drawn as runs, the same picture as each in a style of its own (EDITOR-39). */
class FoundLettersDrawnTest {
    private val found = listOf(
        "tree lamp" to "oak_Tree_lamp_1204.png", "AVA" to "AVAToffice", "ffi" to "Office wall", "otr" to "Oak tree", "fi12" to "Final 12", "τρο" to "Τροχός", "tav" to "Tavern",
    )

    @Test
    fun runsOfLettersLookAsTheLettersOneByOne() = assertDrawnAsWritten(260) { runs, density, direction ->
        val scene = ImageComposeScene((260 * density).toInt(), (200 * density).toInt(), Density(density), Dispatchers.Unconfined) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                EditorTheme {
                    Column {
                        for ((query, title) in found) {
                            val at = matchPositions(query, title)
                            BasicText(buildAnnotatedString {
                                append(title)
                                for (part in if (runs) runsOf(at) else at.map { it..it }) {
                                    addStyle(SpanStyle(color = Theme.colors.accent, fontWeight = FontWeight.SemiBold), part.first, part.last + 1)
                                }
                            }, style = Theme.type.body.copy(color = Theme.colors.text))
                        }
                    }
                }
            }
        }
        try {
            val image = scene.render()
            val pixels = Bitmap.makeFromImage(image)
            IntArray(image.width * image.height) { pixels.getColor(it % image.width, it / image.width) }
        } finally {
            scene.close()
        }
    }
}

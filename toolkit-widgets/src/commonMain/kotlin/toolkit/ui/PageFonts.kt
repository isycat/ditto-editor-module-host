package toolkit.ui

import androidx.compose.ui.text.font.FontWeight

/**
 * The fonts a web page fetches from beside it as it starts (showWebApp), by their paths there. This library's `page`
 * jar holds them (build.gradle.kts), which a program's page build unpacks beside its page.
 */
internal object PageFonts {
    /** The interface's letters, by weight. */
    val letters: Map<String, FontWeight> = mapOf(
        "fonts/interface-light.ttf" to FontWeight.Light,
        "fonts/interface-semilight.ttf" to FontWeight(350),
        "fonts/interface-regular.ttf" to FontWeight.Normal,
        "fonts/interface-semibold.ttf" to FontWeight.SemiBold,
        "fonts/interface-bold.ttf" to FontWeight.Bold,
    )

    /** The signs the letters lack. */
    const val SYMBOLS = "fonts/toolkit-symbols.ttf"
}

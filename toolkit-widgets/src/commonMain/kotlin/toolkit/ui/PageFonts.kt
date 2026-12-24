package toolkit.ui

import com.isycat.compose.ditto.DittoFonts

/**
 * The fonts a web page fetches from beside it as it starts (showWebApp), by their paths there. This library's `page`
 * jar holds them (build.gradle.kts), which a program's page build unpacks beside its page.
 */
internal object PageFonts {
    /** The ditto design's, by the name each has in [DittoFonts.files]. */
    val ditto: Map<String, String> = DittoFonts.files.associateWith { "ditto-fonts/$it" }

    /** The signs the letters lack. */
    const val SYMBOLS = "fonts/toolkit-symbols.ttf"
}

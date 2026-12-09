@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell

import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.windows.GetUserDefaultUILanguage
import platform.windows.LCIDToLocaleName
import platform.windows.WCHARVar

/** The language Windows shows itself in for the person (its display language), as a BCP 47 tag (`en-GB`); else English. */
internal actual val systemLanguageTag: String get() = memScoped {
    val buffer = allocArray<WCHARVar>(LOCALE_NAME_MAX_LENGTH)
    if (LCIDToLocaleName(GetUserDefaultUILanguage().toUInt(), buffer, LOCALE_NAME_MAX_LENGTH, 0u) > 0) {
        buffer.toKString().takeIf { it.isNotEmpty() } ?: "en"
    } else "en"
}

private const val LOCALE_NAME_MAX_LENGTH = 85

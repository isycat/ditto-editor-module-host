@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.windows.GetLocaleInfoW
import platform.windows.LOCALE_SDECIMAL
import platform.windows.LOCALE_USER_DEFAULT
import platform.windows.WCHARVar

/** As the person's region settings have it. */
internal actual val decimalSign: String get() = memScoped {
    val sign = allocArray<WCHARVar>(LONGEST)
    if (GetLocaleInfoW(LOCALE_USER_DEFAULT, LOCALE_SDECIMAL.convert(), sign, LONGEST) == 0) "." else sign.toKString()
}

/** The longest sign Windows keeps, with its end. */
private const val LONGEST = 4

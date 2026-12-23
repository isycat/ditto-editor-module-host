@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import platform.posix.LC_NUMERIC
import platform.posix.freelocale
import platform.posix.localeconv
import platform.posix.newlocale
import platform.posix.uselocale

/** As the person's locale has it (LC_ALL, LC_NUMERIC, LANG), read on this thread alone: the program's own stays C's. */
internal actual val decimalSign: String by lazy {
    val persons = newlocale(1 shl LC_NUMERIC, "", null) ?: return@lazy "."
    val before = uselocale(persons)
    val sign = localeconv()?.pointed?.decimal_point?.toKString()
    uselocale(before)
    freelocale(persons)
    sign?.takeIf { it.isNotEmpty() } ?: "."
}

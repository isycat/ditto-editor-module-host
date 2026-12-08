@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell

import kotlinx.cinterop.toKString
import platform.posix.getenv

/**
 * The person's language as the locale variables name it (`en_GB.UTF-8`), as a BCP 47 tag (`en-GB`): LC_ALL, else
 * LC_MESSAGES, else LANG, as programs read it on Linux; the C locale is English.
 */
internal actual val systemLanguageTag: String get() {
    val name = sequenceOf("LC_ALL", "LC_MESSAGES", "LANG").mapNotNull { getenv(it)?.toKString()?.takeIf(String::isNotEmpty) }
        .firstOrNull()?.substringBefore('.')?.substringBefore('@')
    return if (name == null || name == "C" || name == "POSIX") "en" else name.replace('_', '-')
}

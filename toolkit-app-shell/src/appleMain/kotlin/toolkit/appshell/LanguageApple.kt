package toolkit.appshell

import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier

/** The person's language as macOS names it (`en_GB`), as a BCP 47 tag (`en-GB`). */
internal actual val systemLanguageTag: String get() = NSLocale.currentLocale.localeIdentifier.substringBefore('@').replace('_', '-')

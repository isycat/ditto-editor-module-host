package toolkit.appshell

import toolkit.files.Preferences

// A browser page has no jars to read shipped catalogs from and no directory of the person's own: the program adds the
// translations it bundles itself (Languages.add), before its settings choose the language shown.
internal actual fun loadCatalogs(store: Preferences) = Unit

internal actual val systemLanguageTag: String get() = navigatorLanguage()

private fun navigatorLanguage(): String = js("navigator.language")

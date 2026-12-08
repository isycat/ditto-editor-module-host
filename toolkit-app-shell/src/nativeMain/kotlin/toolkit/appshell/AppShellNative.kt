package toolkit.appshell

import toolkit.files.Preferences

// A native program, like a page, adds the translations it bundles itself (Languages.add) before its settings choose the
// language shown: it reads no jars of shipped catalogs.
internal actual fun loadCatalogs(store: Preferences) = Unit

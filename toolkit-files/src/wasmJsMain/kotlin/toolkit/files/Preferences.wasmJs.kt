@file:OptIn(ExperimentalWasmJsInterop::class)

package toolkit.files

/**
 * Preferences in a browser: the origin's local storage, each key under [prefix] (`editor/` for the shared ones), so
 * programs on one site keep theirs apart.
 */
actual open class Preferences(val prefix: String) {
    actual fun read(key: String): String? = storageGet(prefix + preferenceKey(key))

    actual fun write(key: String, value: String) = runCatching { storageSet(prefix + preferenceKey(key), value) }.let {}

    actual companion object {
        actual fun shared(): Preferences = Preferences("editor/")

        actual fun ofProgram(program: String): Preferences = Preferences("${preferenceKey(program)}/")
    }
}

private fun storageGet(key: String): String? = js("globalThis.localStorage ? globalThis.localStorage.getItem(key) : null")

private fun storageSet(key: String, value: String): Unit = js("globalThis.localStorage && globalThis.localStorage.setItem(key, value)")

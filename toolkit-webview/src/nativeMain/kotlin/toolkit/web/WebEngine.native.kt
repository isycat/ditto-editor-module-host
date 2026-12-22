package toolkit.web

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import toolkit.files.programDirectory
import toolkit.libraries.NativeLibraries

actual val webViews: Boolean get() = true

internal actual val waiting: CoroutineDispatcher get() = Dispatchers.IO

/** toolkit-web in the program's own directory, where packaging puts what a native program starts; its data in the cache beside that directory, the install's. */
internal actual fun webProgram(): WebProgram? {
    val own = programDirectory() ?: return null
    val name = if (NativeLibraries.platform().startsWith("windows")) "toolkit-web.exe" else "toolkit-web"
    return WebProgram(own.resolve(name), (own.parent ?: own).resolve("cache/web"))
}

internal actual val missingEngine: String
    get() = NativeLibraries.platform().let { if (it.startsWith("windows")) NO_WEBVIEW2 else if (it.startsWith("macos")) NO_WKWEBVIEW else NO_WEBKITGTK }

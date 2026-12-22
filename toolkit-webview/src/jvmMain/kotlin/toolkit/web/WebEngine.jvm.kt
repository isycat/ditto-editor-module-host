package toolkit.web

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import toolkit.files.Install
import toolkit.files.filePath
import toolkit.shell.PackedProgram

actual val webViews: Boolean get() = true

internal actual val waiting: CoroutineDispatcher get() = Dispatchers.IO

internal actual fun webProgram(): WebProgram? {
    val file = PackedProgram.file(WebProgram::class.java.classLoader, "toolkit/web/native", "toolkit-web", beside = listOf("WebView2Loader.dll")) ?: return null
    return WebProgram(file.filePath, Install.cache("web").filePath)
}

internal actual val missingEngine: String
    get() = System.getProperty("os.name").let { if (it.startsWith("Windows")) NO_WEBVIEW2 else if (it.startsWith("Mac")) NO_WKWEBVIEW else NO_WEBKITGTK }

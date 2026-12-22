package toolkit.web

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

actual val webViews: Boolean get() = false

internal actual val waiting: CoroutineDispatcher get() = Dispatchers.Default

internal actual fun webProgram(): WebProgram? = null

internal actual val missingEngine: String get() = "A page shows in the desktop program"

package toolkit.ui

import toolkit.appshell.keys.KeyCodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal actual suspend fun <T> filing(work: suspend () -> T): T = withContext(NonCancellable + Dispatchers.Default) { work() }

/** The browser keeps F12 for its developer tools. */
internal actual val feedbackKeyCode: Int = KeyCodes.F8

package toolkit.ui

import toolkit.appshell.keys.KeyCodes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal actual suspend fun <T> filing(work: suspend () -> T): T = withContext(NonCancellable) {
    val done = CompletableDeferred<T>()
    Thread({ done.completeWith(runCatching { runBlocking { work() } }) }, "bug report").apply { isDaemon = false }.start()
    done.await()
}

internal actual val feedbackKeyCode: Int = KeyCodes.F12

package toolkit.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.withContext

internal actual suspend fun <T> filing(work: () -> T): T = withContext(NonCancellable) {
    val done = CompletableDeferred<T>()
    Thread({ done.completeWith(runCatching(work)) }, "bug report").apply { isDaemon = false }.start()
    done.await()
}

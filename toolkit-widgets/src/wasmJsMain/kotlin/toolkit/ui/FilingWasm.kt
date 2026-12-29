package toolkit.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal actual suspend fun <T> filing(work: suspend () -> T): T = withContext(NonCancellable + Dispatchers.Default) { work() }

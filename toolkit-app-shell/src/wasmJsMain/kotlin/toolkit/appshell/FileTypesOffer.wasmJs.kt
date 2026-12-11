package toolkit.appshell

import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.CoroutineContext

internal actual val offerContext: CoroutineContext get() = Dispatchers.Default

package toolkit.appshell

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlin.coroutines.CoroutineContext

internal actual val offerContext: CoroutineContext get() = Dispatchers.IO

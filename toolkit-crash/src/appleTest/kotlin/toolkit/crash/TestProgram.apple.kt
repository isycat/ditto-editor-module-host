package toolkit.crash

import platform.Foundation.NSBundle

internal actual fun testProgram(): String = checkNotNull(NSBundle.mainBundle.executablePath) { "no executable path" }

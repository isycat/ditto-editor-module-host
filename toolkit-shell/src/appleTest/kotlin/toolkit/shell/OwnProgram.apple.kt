package toolkit.shell

import platform.Foundation.NSBundle

internal actual fun ownProgram(): String = checkNotNull(NSBundle.mainBundle.executablePath)

package toolkit.files

import platform.Foundation.NSBundle

// macOS: the main bundle's executable.
actual fun programDirectory(): FilePath? = NSBundle.mainBundle.executablePath?.let(FilePath::of)?.parent

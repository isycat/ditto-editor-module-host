package toolkit.files

internal actual fun systemEnvironment(name: String): String? = NativeFiles.environment(name)

internal actual fun userHomeDirectory(): String? = NativeFiles.userHome()

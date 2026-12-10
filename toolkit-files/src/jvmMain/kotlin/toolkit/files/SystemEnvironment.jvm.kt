package toolkit.files

internal actual fun systemEnvironment(name: String): String? = System.getenv(name)

internal actual fun userHomeDirectory(): String? = System.getProperty("user.home")

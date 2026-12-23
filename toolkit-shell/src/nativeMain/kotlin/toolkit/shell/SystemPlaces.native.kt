package toolkit.shell

internal actual fun setting(name: String): String? = environmentVariable(name)?.takeIf { it.isNotBlank() }

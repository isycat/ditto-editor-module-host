package toolkit.files

/** The environment variable [name] of this run, or null where it has none (and always in a browser). */
internal expect fun systemEnvironment(name: String): String?

/** The person's home directory as the system names it, or null where it does not (a browser). */
internal expect fun userHomeDirectory(): String?

/** The person's home directory, as the system names it; null where it names none (a browser). */
fun userHome(): FilePath? = userHomeDirectory()?.takeIf { it.isNotEmpty() }?.let(FilePath::of)

package toolkit.ui

internal actual fun ran(command: String): Int =
    ProcessBuilder(if (system == "windows") listOf("cmd", "/c", command) else listOf("sh", "-c", command)).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.INHERIT).start().waitFor()

internal actual val system: String = System.getProperty("os.name").lowercase().let { if (it.startsWith("windows")) "windows" else if (it.startsWith("mac")) "macos" else "linux" }

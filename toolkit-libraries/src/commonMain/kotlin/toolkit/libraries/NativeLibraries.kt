package toolkit.libraries

/**
 * The toolkit's and the program's own native libraries (crash handler, audio, render, IDE): where each runtime finds
 * them, and the names they go by on each system. Finding one is the runtime's own: a JVM loads a library from a file it
 * finds as its class path or app directory says; a native program from its own directory (docs/native-services.md).
 */
expect object NativeLibraries {
    /** The platform as the build names its directories: `windows-x86_64`, `linux-x86_64`, `macos-aarch64`. */
    fun platform(): String

    /** The file a library called [name] is on this system: `ditto-ide.dll`, `libditto-ide.so`, `libditto-ide.dylib`. */
    fun fileName(name: String): String
}

/** The file of a library called [name] on [system] (`windows`, `macos`, `linux`): its loader's own naming. */
internal fun libraryFileName(system: String, name: String): String = when (system) {
    "windows" -> "$name.dll"
    "macos" -> "lib$name.dylib"
    else -> "lib$name.so"
}

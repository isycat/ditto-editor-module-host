package toolkit.files

/**
 * What an application remembers for the person using it, across projects. Each value is a small text file in
 * [directory], written whole and atomically, as on the JVM.
 */
actual open class Preferences(val directory: FilePath) {
    actual fun read(key: String): String? =
        runCatching { NativeFiles.read(directory.resolve(preferenceKey(key)).text).decodeToString() }.getOrNull()

    actual fun write(key: String, value: String) {
        val file = directory.resolve(preferenceKey(key))
        runCatching {
            NativeFiles.makeDirectories(directory.text)
            NativeFiles.writeWhole(file.text, value.encodeToByteArray(), flushed = false)
        }
    }

    actual companion object {
        /** The one directory the product keeps the person's own small files in: [Product.home]. */
        fun home(): FilePath = Product.home()

        /** The preferences the editor and the tools made of its parts share: `editor` under [home]. */
        actual fun shared(): Preferences = Preferences(home().resolve("editor"))

        /** What the program [program] keeps of its own: [program] under [home]. */
        actual fun ofProgram(program: String): Preferences = Preferences(home().resolve(preferenceKey(program)))
    }
}

/**
 * The program family a native run belongs to, by its [id], as the JVM's `Product`: it names what the toolkit keeps for
 * the person ([home], `~/.<id>`). A native program names it first thing ([start]).
 */
actual object Product {
    private var named: String? = null
    private var maker: String? = null

    /** Names this run's product [id] and its maker, [company], before anything of the toolkit reads them. */
    actual fun start(id: String, company: String) {
        require(id.isNotEmpty() && id.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) { "a product id is lowercase letters, digits and hyphens: \"$id\"" }
        require(company.isNotBlank()) { "a product has a maker" }
        named = id
        maker = company
    }

    /** This run's product, as [start] named it. */
    actual val id: String get() = named ?: error("this run names no product: its main calls Product.start first")

    /** Whether [start] has named it. */
    internal val isNamed: Boolean get() = named != null

    /** The product's maker, as [start] named it. */
    actual val company: String get() = maker ?: error("this run names no company: its main calls Product.start first")

    /**
     * The one directory the product keeps the person's own small files in: `.<id>` in their home directory, in plain
     * sight; or the directory the environment variable `<ID>_PREFERENCES_HOME` names, as tests name one of their own.
     */
    fun home(): FilePath {
        NativeFiles.environment(id.uppercase().replace('-', '_') + "_PREFERENCES_HOME")?.let { return FilePath.of(it) }
        val user = NativeFiles.userHome() ?: error("no home directory")
        return FilePath.of(user).resolve(".$id")
    }
}

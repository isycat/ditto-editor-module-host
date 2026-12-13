package toolkit.files

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * What an application remembers for the person using it, across projects. Each value is a small text file in
 * [directory], in the user's configuration directory, written atomically.
 */
actual open class Preferences(val directory: Path) {
    actual fun read(key: String): String? = file(key).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    actual fun write(key: String, value: String) {
        runCatching {
            Files.createDirectories(directory)
            val target = file(key)
            val temporary = target.resolveSibling(target.fileName.toString() + ".saving")
            temporary.writeText(value)
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    private fun file(key: String): Path = directory.resolve(preferenceKey(key))

    actual companion object {
        /** The one directory the product keeps the person's own small files in: [Product.home]. */
        fun home(): Path = Product.home()

        /**
         * The preferences the editor and the tools made of its parts share (the code editors' among them), so a choice
         * made in one holds in the others: `editor` under [home].
         */
        actual fun shared(): Preferences = Preferences(home().resolve("editor"))

        /** What the program [program] keeps of its own: [program] under [home]. */
        actual fun ofProgram(program: String): Preferences = Preferences(home().resolve(preferenceKey(program)))
    }
}

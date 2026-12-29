package toolkit.files

import java.nio.file.Path
import kotlin.io.path.Path

/**
 * Where the product keeps what is large and can be made again (downloads, builds, caches, crash dumps): with the
 * install, never in the system's application data directories. An installed app is one program; its `apps` directory holds
 * what it unpacked and these, named for this run by its launcher's options (the product's `apps` property:
 * `dittocad.apps`). That directory is beside the program, or, where its packaging says so (toolkit.packaging's `--home`),
 * in the product's directory in the person's home, `~/.dittocad/apps`, wherever the program is. The person's own small files
 * are [Product.home]'s.
 */
object Install {
    /** The system property naming the apps directory of the program the app was started by. */
    val property: String get() = propertyOf(Product.id)

    /** The product [product]'s apps directory property, as a packaging tool names it for the product it packages. */
    fun propertyOf(product: String): String = "$product.apps"

    /** The apps directory of the program this app was started by; null for a run from no install (a build's or a test's). */
    fun apps(): Path? = System.getProperty(property)?.takeIf { it.isNotBlank() }?.let { Path(it).toAbsolutePath().normalize() }

    /**
     * The directory [name] of what the product can make again: in [apps]' `cache`; for a run from no install, `cache` under
     * the home the run was given ([Product.givenHome]), as a test's is, else the product's [Product.id] in the system's
     * temporary directory, as a build's run has no install to keep it with.
     */
    fun cache(name: String): Path {
        val root = apps()?.resolve("cache")
            ?: Product.givenHome()?.resolve("cache")
            ?: Path(System.getProperty("java.io.tmpdir"), Product.id)
        return root.resolve(name)
    }
}

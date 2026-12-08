package toolkit.files

import java.nio.file.Path
import kotlin.io.path.Path

/**
 * Where the product keeps what is large and can be made again (downloads, builds, caches, crash dumps): with the
 * install, never in the person's home or the system's application data directories. An installed app is one program; the
 * `apps` directory beside it holds what it unpacked and these, named for this run by its launcher's options (the
 * product's `apps` property: `moonshine.apps`). The person's own small files are [Product.home]'s.
 */
object Install {
    /** The system property naming the apps directory beside the program the app was started by. */
    val property: String get() = propertyOf(Product.id)

    /** The product [product]'s apps directory property, as a packaging tool names it for the product it packages. */
    fun propertyOf(product: String): String = "$product.apps"

    /** The apps directory beside the program this app was started by; null for a run from no install (a build's or a test's). */
    fun apps(): Path? = System.getProperty(property)?.takeIf { it.isNotBlank() }?.let { Path(it).toAbsolutePath().normalize() }

    /**
     * The directory [name] of what the product can make again: in [apps]' `cache`; for a run from no install, `cache` under
     * the directory [Product.homeProperty] names where a test names one, else the product's [Product.id] in the system's
     * temporary directory, as a build's run has no install to keep it with.
     */
    fun cache(name: String): Path {
        val root = apps()?.resolve("cache")
            ?: System.getProperty(Product.homeProperty)?.let { Path(it, "cache") }
            ?: Path(System.getProperty("java.io.tmpdir"), Product.id)
        return root.resolve(name)
    }
}

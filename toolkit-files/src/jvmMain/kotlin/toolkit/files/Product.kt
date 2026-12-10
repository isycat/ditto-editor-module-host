package toolkit.files

import java.nio.file.Path
import kotlin.io.path.Path

/**
 * The program family this run belongs to, by its [id], as dittoCAD's `dittocad`. It names what the
 * toolkit keeps for the person ([home], `~/.<id>`), the system properties that move it ([property]), and what it
 * writes where people and the system read it (file associations, crash reports). A program's launcher names it with
 * the system properties [PROPERTY] and [COMPANY_PROPERTY], which the build gives its runs and tests too; a program started without one names it
 * first thing ([start]). The toolkit names none of its own.
 */
actual object Product {
    /** The system property a run's product is named by. */
    const val PROPERTY = "toolkit.product"

    /** Names this run's product [id] and its maker, [company], before anything of the toolkit reads them. */
    actual fun start(id: String, company: String) {
        require(valid(id)) { "a product id is lowercase letters, digits and hyphens: \"$id\"" }
        require(company.isNotBlank()) { "a product has a maker" }
        System.setProperty(PROPERTY, id)
        System.setProperty(COMPANY_PROPERTY, company)
    }

    /** This run's product, as its launcher or [start] named it. */
    actual val id: String
        get() = System.getProperty(PROPERTY)?.takeIf(::valid)
            ?: error("this run names no product: its launcher sets -D$PROPERTY=<id>, or its main calls Product.start first")

    /** The system property a run's product's maker is named by. */
    const val COMPANY_PROPERTY = "toolkit.company"

    /** The product's maker, as its launcher names it ([COMPANY_PROPERTY]): `isycat`. It leads the product's apps' ids on the taskbar. */
    actual val company: String
        get() = System.getProperty(COMPANY_PROPERTY)?.takeIf { it.isNotBlank() }
            ?: error("this run names no company: its launcher sets -D$COMPANY_PROPERTY=<company>, or its main calls Product.start first")

    /** The product's system property [name]: `dittocad.apps` for `apps`. */
    fun property(name: String): String = "$id.$name"

    /**
     * The one directory the product keeps the person's own small files in, on every system: `.<id>` in their home directory,
     * in plain sight, never the system's application data directories. Nothing large goes here: what is large lives with
     * the project or with the install. Or the directory its `preferences.home` property names, as tests name one of their
     * own, so they neither read the person's choices nor change them.
     */
    fun home(): Path = System.getProperty(property(HOME))?.let(::Path) ?: Path(System.getProperty("user.home"), ".$id")

    /** The property naming the directory [home] is in place of the person's. */
    val homeProperty: String get() = property(HOME)

    private const val HOME = "preferences.home"

    private fun valid(id: String) = id.isNotEmpty() && id.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
}

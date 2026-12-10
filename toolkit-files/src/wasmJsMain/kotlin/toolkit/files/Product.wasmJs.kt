package toolkit.files

/** The program family a browser run belongs to, by its [id], as the native `Product`: named first thing ([start]). */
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

    /** The product's maker, as [start] named it. */
    actual val company: String get() = maker ?: error("this run names no company: its main calls Product.start first")
}

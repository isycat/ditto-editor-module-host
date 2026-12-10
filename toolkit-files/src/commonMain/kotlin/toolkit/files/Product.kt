package toolkit.files

/**
 * The program family this run belongs to, by its [id], as dittoCAD's `dittocad`: it names what the toolkit keeps for the
 * person (`~/.<id>`) and what it writes where people and the system read it. A program names it first thing ([start]);
 * the JVM's launcher may instead name it with system properties (`toolkit.product`). The toolkit names none of its own.
 * Where the person's directory is ([home]) differs by platform: the JVM's gives a path of its own kind.
 */
expect object Product {
    /** Names this run's product [id] and its maker, [company], before anything of the toolkit reads them. */
    fun start(id: String, company: String)

    /** This run's product, as it was named. */
    val id: String

    /** The product's maker, as it was named: `isycat`. */
    val company: String
}

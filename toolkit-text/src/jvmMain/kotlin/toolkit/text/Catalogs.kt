package toolkit.text

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.readText

/**
 * Adds the catalogs every jar on [loader]'s class path ships: toolkit/text/<language>.po, each jar listing its own in
 * toolkit/text/languages, one name a line, as a class path cannot list a folder by itself.
 */
fun Languages.addShipped(loader: ClassLoader = Languages::class.java.classLoader) {
    val names = loader.getResources("toolkit/text/languages").toList().flatMap { list ->
        list.openStream().use { it.readBytes().decodeToString() }.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }.toSortedSet()
    // Each jar's catalog of a language: the program's own and its modules', merged as one language.
    for (name in names) for (file in loader.getResources("toolkit/text/$name.po").toList()) {
        add(Catalog.of(Po.read(file.openStream().use { it.readBytes().decodeToString() })))
    }
}

/**
 * Adds the catalogs in [folder] (a person's own, `languages` in the product's folder): every .po file there. Returns those that could
 * not be read, each with why, for the program to say.
 */
fun Languages.addFolder(folder: Path): List<Pair<Path, String>> {
    if (!folder.isDirectory()) return emptyList()
    val failed = mutableListOf<Pair<Path, String>>()
    Files.list(folder).use { files ->
        for (file in files.filter { it.extension == "po" }.sorted().toList()) {
            try {
                add(Catalog.of(Po.read(file.readText())))
            } catch (e: IllegalArgumentException) {
                failed += file to (e.message ?: e.toString())
            }
        }
    }
    return failed
}

package toolkit.text

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

/**
 * Adds the catalogs every jar on [loader]'s class path ships: toolkit/text/<language>.ftl, each jar listing its own in
 * toolkit/text/languages, one language a line, as a class path cannot list a directory by itself. Each language's files
 * are read in one go.
 */
fun Languages.addShipped(loader: ClassLoader = Languages::class.java.classLoader) {
    val codes = loader.getResources("toolkit/text/languages").toList().flatMap { list ->
        list.openStream().use { it.readBytes().decodeToString() }.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }.toSortedSet()
    // Each jar's catalog of a language: the program's own and its modules', merged as one language.
    for (code in codes) add(code, loader.getResources("toolkit/text/$code.ftl").toList().map { file -> file.openStream().use { it.readBytes().decodeToString() } })
}

/**
 * Adds the catalogs in [directory] (a person's own, `languages` in the product's directory): every <language>.ftl
 * there, whose messages stand before those shipped, so a translator's file adds to and corrects them. Returns what of
 * them does not read as Fluent, each with its file, for the program to say; the rest is added.
 */
fun Languages.addDirectory(directory: Path): List<Pair<Path, String>> {
    if (!directory.isDirectory()) return emptyList()
    val failed = mutableListOf<Pair<Path, String>>()
    val files = Files.list(directory).use { list -> list.filter { it.extension == "ftl" }.sorted().toList() }
    for ((code, ofLanguage) in files.groupBy { it.nameWithoutExtension }) {
        for ((i, problem) in add(code, ofLanguage.map { it.readText() }, own = true)) failed += ofLanguage[i] to problem
    }
    return failed
}

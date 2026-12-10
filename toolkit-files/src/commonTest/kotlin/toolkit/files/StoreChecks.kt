package toolkit.files

import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What every store on a computer does alike, run by each one's own test: a temporary directory of its own, a file's and
 * a directory's last change, the real path, a copy, and a walk that leaves out the directories it is told to.
 */
suspend fun checkTemporaryTimesRealPathsCopiesAndWalks(store: FileStore) {
    val root = store.temporaryDirectory("toolkit-walk-")
    assertTrue(root.name.startsWith("toolkit-walk-"), "named from its prefix: $root")
    assertEquals(FileKind.DIRECTORY, store.kind(root))
    assertTrue(store.entries(root).isEmpty(), "made empty")
    assertTrue(store.temporaryDirectory("toolkit-walk-") != root, "each one new")
    val oak = root.resolve("src/oak.kt")
    store.write(oak, byteArrayOf(7, 8))
    store.write(root.resolve("src/deep/birch.kt"), byteArrayOf(9))
    store.write(root.resolve("build/out.class"), byteArrayOf(1))
    assertNotNull(store.modified(oak))
    assertNotNull(store.modified(root.resolve("src")))
    assertNull(store.modified(root.resolve("none.kt")))
    assertEquals(root, store.realPath(root), "a temporary directory is named as the system finally names it")
    assertEquals(oak, store.realPath(root.resolve("src/deep/../oak.kt")))
    assertFailsWith<FileProblem> { store.realPath(root.resolve("none.kt")) }
    store.copy(oak, root.resolve("copy/oak.kt"))
    assertContentEquals(byteArrayOf(7, 8), store.read(root.resolve("copy/oak.kt")))
    val walked = store.walk(root) { it.path.name != "build" }.map { it.path.text.removePrefix(root.text) }
    assertEquals(listOf("/build", "/copy", "/copy/oak.kt", "/src", "/src/deep", "/src/deep/birch.kt", "/src/oak.kt"), walked)
    for (entry in store.walk(root).reversed()) store.delete(entry.path)
    store.delete(root)
    assertNull(store.kind(root))
}

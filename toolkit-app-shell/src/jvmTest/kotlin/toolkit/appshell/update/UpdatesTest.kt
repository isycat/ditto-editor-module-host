package toolkit.appshell.update

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.packaging.ReleaseSigning
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A program's updates from its start to its next, off a server that answers as GitHub does (the list of releases, a
 * release's file by a redirect, parts of it), with releases signed as `sign-release` signs them.
 */
class UpdatesTest {
    private val directory = Files.createTempDirectory("updates")
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val program = FilePath.of(directory.resolve(if (windows) "notes.cmd" else "notes").toString())
    private val preferences = Preferences(directory.resolve("preferences"))
    private val signing = ReleaseSigning.read(ReleaseSigning.newKey().byteInputStream())!!
    private val said = ArrayList<String>()
    private val started = ArrayList<List<FilePath>>()
    private var today = "2026-12-30"

    /** What the server has, by path; and how often each was asked for. */
    private val pages = HashMap<String, ByteArray>()
    private val asked = ArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                asked += path
                val range = it.requestHeaders.getFirst("Range")?.let { range -> Regex("bytes=(\\d+)-(\\d+)").matchEntire(range)!!.destructured }
                val body = pages[path.removePrefix("/stored")]
                when {
                    body == null -> it.sendResponseHeaders(404, -1)
                    path.startsWith("/isycat/") -> { it.responseHeaders.add("Location", "/stored$path"); it.sendResponseHeaders(302, -1) }
                    range != null -> {
                        val (from, to) = range
                        val part = body.copyOfRange(from.toInt(), minOf(to.toInt() + 1, body.size))
                        it.sendResponseHeaders(206, part.size.toLong())
                        it.responseBody.write(part)
                    }
                    else -> { it.sendResponseHeaders(200, body.size.toLong()); it.responseBody.write(body) }
                }
            }
        }
        start()
    }

    @AfterTest
    fun cleanUp() {
        server.stop(0)
        directory.toFile().deleteRecursively()
    }

    private fun script(version: String): ByteArray =
        (if (windows) "@(echo notes $version)>\"%TOOLKIT_UPDATE_TRIAL%\"\r\n" else "#!/bin/sh\nprintf '%s' 'notes $version' > \"\$TOOLKIT_UPDATE_TRIAL\"\n").encodeToByteArray()

    private fun install(version: String) {
        Disk.write(program, script(version))
        makeRunnable(program)
    }

    /** Releases [version] on the server, its program saying it is [says], signed by [by]. */
    private fun release(version: String, says: String = version, by: ReleaseSigning = signing) {
        val file = directory.resolve("release/notes").also { Files.createDirectories(it.parent) }
        Files.write(file, script(says))
        pages["/isycat/notes/releases/download/release-$version/notes"] = script(says)
        pages["/isycat/notes/releases/download/release-$version/update.json"] = by.manifest("notes", version, mapOf(updateSystemName to file)).encodeToByteArray()
        pages["/repos/isycat/notes/releases"] = """[{"tag_name":"release-$version","assets":[{"name":"update.json"}]}]""".encodeToByteArray()
    }

    /** The updates of the program as it runs in [version], started now. */
    private fun run(version: String): Updates {
        val address = "http://127.0.0.1:${server.address.port}"
        val desktop = DesktopUpdates(program, pauses = listOf(0))
        val system = object : UpdateSystem by desktop {
            override val today: String get() = this@UpdatesTest.today
            override fun start(files: List<FilePath>) { started += files }
        }
        return Updates.of(UpdaterConfig("isycat/notes", signing.publicKey, version = version, server = ReleaseServer(address, address)), "notes", null, preferences, said::add, system)!!
    }

    private val installed get() = Disk.read(program).decodeToString().substringAfter("notes ").takeWhile { it.isDigit() || it == '.' }
    private fun beside() = Files.list(directory).use { all -> all.filter(Files::isRegularFile).map { it.fileName.toString() }.toList() }

    @Test
    fun nowBringsItInAndStartsAnew() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        val updates = run("1.3.0")
        updates.look()
        assertEquals("1.4.0", updates.asking?.version)
        assertEquals("1.3.0", installed, "nothing before the person says so")
        var restarts = 0
        updates.now { restarts++ }
        assertEquals(1, restarts, "$said")
        assertNull(updates.asking)
        assertEquals("1.4.0", installed)
        val next = run("1.4.0")
        assertTrue(!next.goesBack(emptyList()))
        next.look()
        assertNull(next.asking)
        next.started()
        assertEquals(listOf(program.name), beside())
    }

    @Test
    fun forNextLaunchBringsItInUnseenAndAsksNoMore() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        val updates = run("1.3.0")
        updates.look()
        updates.nextLaunch()
        assertNull(updates.asking)
        assertEquals("1.4.0", installed)
        val another = run("1.3.0")
        another.look()
        assertNull(another.asking, "it is in place already")
    }

    @Test
    fun whatWasForTheNextLaunchAndDidNotArriveIsBroughtInAtTheNextStart() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        val file = pages.remove("/isycat/notes/releases/download/release-1.4.0/notes")!!
        val updates = run("1.3.0")
        updates.look()
        updates.nextLaunch()
        assertEquals("1.3.0", installed)
        assertNull(updates.failure, "nobody waits for it")
        pages["/isycat/notes/releases/download/release-1.4.0/notes"] = file
        val next = run("1.3.0")
        next.look()
        assertNull(next.asking, "it was answered before")
        assertEquals("1.4.0", installed)
    }

    @Test
    fun notTodayAsksAgainOnTheNextDate() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        run("1.3.0").run { look(); notToday(); assertNull(asking) }
        run("1.3.0").run { look(); assertNull(asking) }
        release("1.5.0")
        run("1.3.0").run { look(); assertNull(asking, "not for a newer one either") }
        today = "2026-12-31"
        run("1.3.0").run { look(); assertEquals("1.5.0", asking?.version) }
        assertEquals("1.3.0", installed)
    }

    @Test
    fun aReleaseNotSignedWithTheProgramsKeyIsNeverOffered() = runBlocking {
        install("1.3.0")
        release("1.4.0", by = ReleaseSigning.read(ReleaseSigning.newKey().byteInputStream())!!)
        val updates = run("1.3.0")
        updates.look()
        assertNull(updates.asking)
        assertTrue(said.single().contains("not signed"), "$said")
        assertTrue(asked.none { it.endsWith("/notes") }, "nothing of it is downloaded")
    }

    @Test
    fun anOlderOrTheSameVersionIsNeverOffered() = runBlocking {
        install("1.4.0")
        release("1.4.0")
        run("1.4.0").run { look(); assertNull(asking) }
        run("1.5.0").run { look(); assertNull(asking) }
    }

    @Test
    fun aPrivateRepositoryAsksNothing() = runBlocking {
        install("1.3.0")
        val updates = run("1.3.0")
        updates.look()
        assertNull(updates.asking)
        assertNull(updates.failure)
    }

    @Test
    fun whyNowFailedIsSaidAndTheProgramStays() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        pages.remove("/isycat/notes/releases/download/release-1.4.0/notes")
        val updates = run("1.3.0")
        updates.look()
        updates.now { error("it does not start anew") }
        assertNotNull(updates.failure)
        assertEquals("1.3.0", installed)
        updates.close()
        assertNull(updates.asking)
        run("1.3.0").run { look(); assertEquals("1.4.0", asking?.version, "the next start asks again") }
    }

    @Test
    fun aVersionThatDoesNotStartIsNotOfferedAgain() = runBlocking {
        install("1.3.0")
        release("1.4.0", says = "9.9.9")
        val updates = run("1.3.0")
        updates.look()
        updates.now { error("it does not start anew") }
        assertNotNull(updates.failure)
        assertEquals("1.3.0", installed)
        run("1.3.0").run { look(); assertNull(asking) }
        release("1.4.1")
        run("1.3.0").run { look(); assertEquals("1.4.1", asking?.version, "the one after it is") }
    }

    @Test
    fun aVersionThatNeverGetsGoingGivesWayToTheOneBefore() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        run("1.3.0").run { look(); nextLaunch() }
        val files = listOf(FilePath.of("/a/b.note"))
        repeat(3) { assertTrue(!run("1.4.0").goesBack(files), "start ${it + 1}") }
        assertEquals("1.4.0", installed)
        assertTrue(run("1.4.0").goesBack(files))
        assertEquals("1.3.0", installed)
        assertEquals(listOf(files), started, "the one before opens what was asked for")
        run("1.3.0").run { assertTrue(!goesBack(files)); look(); assertNull(asking, "nor is it offered again"); started() }
        assertEquals(listOf(program.name), beside())
    }

    @Test
    fun oneThatRunsStays() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        run("1.3.0").run { look(); nextLaunch(); started() }
        assertEquals(2, beside().size, "the one still running does not let go of itself")
        repeat(5) { run("1.4.0").run { assertTrue(!goesBack(emptyList())); started() } }
        assertEquals("1.4.0", installed)
    }

    @Test
    fun aBuildWithoutAVersionIsNeverUpdated() {
        assertNull(Updates.of(UpdaterConfig("isycat/notes", signing.publicKey), "notes", "native", preferences, said::add, DesktopUpdates(program)))
        assertNull(Updates.of(UpdaterConfig("isycat/notes", signing.publicKey, version = "1.0"), "notes", null, preferences, said::add, DesktopUpdates(null)))
        assertNull(updateSystem(), "nobody is at a test")
    }

    @Test
    fun theCommandsThatSignAReleaseReadTheirKeyAlone() {
        val key = ReleaseSigning.newKey()
        assertEquals(key.substringAfter('.'), ReleaseSigning.read("$key\r\n".byteInputStream())?.publicKey)
        for (damaged in listOf("", "x", key.dropLast(1), key.drop(9), key.substringBefore('.') + "." + ReleaseSigning.newKey().substringAfter('.'))) assertNull(ReleaseSigning.read(damaged.byteInputStream()))
    }
}

package toolkit.updates

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.packaging.ReleaseSigning
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A program's updates from its start to its next, off a server that answers as GitHub does (the list of releases, a
 * release's file by a redirect, parts of it), with releases signed as `sign-release` signs them.
 */
class UpdaterTest {
    private val directory = Files.createTempDirectory("updates")
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val program = FilePath.of(directory.resolve(if (windows) "notes.cmd" else "notes").toString())
    private val signing = ReleaseSigning.read(ReleaseSigning.newKey().byteInputStream())!!
    private val said = ArrayList<String>()
    private val started = ArrayList<List<String>>()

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

    private val address = "http://127.0.0.1:${server.address.port}"
    private val config = UpdaterConfig("isycat/notes", signing.publicKey, server = ReleaseServer(address, address))

    /** What updates the program as it runs in [version], started now. */
    private fun run(version: String): DesktopMachine {
        val place = ProgramPlace(program, pauses = listOf(0))
        val here = object : Place by place {
            override fun start(arguments: List<String>) { started += arguments }
        }
        return DesktopMachine(config, "notes", version, { said += it }, here)
    }

    private val installed get() = Disk.read(program).decodeToString().substringAfter("notes ").takeWhile { it.isDigit() || it == '.' }
    private fun beside() = Files.list(directory).use { all -> all.filter(Files::isRegularFile).map { it.fileName.toString() }.toList() }

    @Test
    fun aFoundUpdateIsInPlaceOnceAskedForAndNotBefore() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        val updater = Updater(run("1.3.0"))
        assertTrue(updater.canUpdate)
        updater.start()
        val update = updater.check()!!
        assertEquals("1.4.0", update.version)
        assertEquals("1.3.0", installed, "nothing before the program says so")
        val shares = ArrayList<Float>()
        assertTrue(update.install { shares += it }, "$said")
        assertNull(update.problem)
        assertEquals(1f, shares.last())
        assertEquals("1.4.0", installed)
        assertTrue(update.install(), "asked again, it is there")
        assertNull(run("1.3.0").check(), "in place already, for another copy that runs")
        val next = run("1.4.0")
        assertTrue(!next.goesBack(emptyList()))
        assertNull(next.check())
        next.runsWell()
        assertEquals(listOf(program.name), beside())
    }

    @Test
    fun startedAnewTheNewOneWaitsForTheOneThatAsked() = runBlocking {
        install("1.3.0")
        assertTrue(run("1.3.0").startAnew(listOf("a.note")))
        assertEquals(listOf(listOf("a.note")), started)
        val word = directory.resolve(".notes.update")
        assertEquals("ends ${ProcessHandle.current().pid()}\n", Files.readString(word))
        val ends = ProcessBuilder(if (windows) listOf("ping", "-n", "2", "127.0.0.1") else listOf("sleep", "1")).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        Files.writeString(word, "ends ${ends.pid()}\n")
        run("1.4.0").start(emptyList(), null)
        assertTrue(!ends.isAlive)
        assertEquals(listOf(program.name), beside())
    }

    @Test
    fun aReleaseNotSignedWithTheProgramsKeyIsNeverOffered() = runBlocking {
        install("1.3.0")
        release("1.4.0", by = ReleaseSigning.read(ReleaseSigning.newKey().byteInputStream())!!)
        assertNull(run("1.3.0").check())
        assertTrue(said.single().contains("not signed"), "$said")
        assertTrue(asked.none { it.endsWith("/notes") }, "nothing of it is downloaded")
    }

    @Test
    fun anOlderOrTheSameVersionIsNeverOffered() = runBlocking {
        install("1.4.0")
        release("1.4.0")
        assertNull(run("1.4.0").check())
        assertNull(run("1.5.0").check())
    }

    @Test
    fun aPrivateRepositoryHasNothing() = runBlocking {
        install("1.3.0")
        assertNull(run("1.3.0").check())
        assertTrue(said.single().contains("no releases to read"), "$said")
    }

    @Test
    fun aDownloadThatFailsLeavesTheProgramAndIsOfferedAgain() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        val file = pages.remove("/isycat/notes/releases/download/release-1.4.0/notes")!!
        val update = run("1.3.0").check()!!
        assertTrue(!update.install())
        assertEquals(UpdateProblem.OFFLINE, update.problem)
        assertEquals("1.3.0", installed)
        pages["/isycat/notes/releases/download/release-1.4.0/notes"] = file + 1
        assertTrue(run("1.3.0").check()!!.run { install(); problem == null }, "what is past its end is not read")
    }

    @Test
    fun aVersionThatDoesNotStartIsNotOfferedAgain() = runBlocking {
        install("1.3.0")
        release("1.4.0", says = "9.9.9")
        val update = run("1.3.0").check()!!
        assertTrue(!update.install())
        assertEquals(UpdateProblem.DOES_NOT_START, update.problem)
        assertEquals("1.3.0", installed)
        run("1.3.0").runsWell()
        assertNull(run("1.3.0").check())
        release("1.4.1")
        assertEquals("1.4.1", run("1.3.0").check()?.version, "the one after it is")
        run("1.4.1").runsWell()
        assertEquals(listOf(program.name), beside(), "a later one runs: nothing more to keep")
    }

    @Test
    fun aVersionThatNeverGetsGoingGivesWayToTheOneBefore() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        assertTrue(run("1.3.0").check()!!.install())
        val files = listOf("/a/b.note")
        repeat(3) { assertTrue(!run("1.4.0").goesBack(files), "start ${it + 1}") }
        assertEquals("1.4.0", installed)
        assertTrue(run("1.4.0").goesBack(files))
        assertEquals("1.3.0", installed)
        assertEquals(listOf(files), started, "the one before opens what was asked for")
        run("1.3.0").run { assertTrue(!goesBack(files)); assertNull(check(), "nor is it offered again"); runsWell() }
        assertEquals(setOf(program.name, ".notes.update"), beside().toSet())
    }

    @Test
    fun oneThatRunsStays() = runBlocking {
        install("1.3.0")
        release("1.4.0")
        run("1.3.0").run { check()!!.install(); runsWell() }
        assertEquals(3, beside().size, "the one still running does not let go of itself")
        repeat(5) { run("1.4.0").run { assertTrue(!goesBack(emptyList())); runsWell() } }
        assertEquals("1.4.0", installed)
    }

    @Test
    fun aBuildWithoutAVersionIsNeverUpdated() = runBlocking {
        val build = DesktopMachine(config, "notes", "native", { said += it }, ProgramPlace(program))
        assertTrue(!build.canUpdate)
        assertNull(build.check())
        val none = Updater(config, "notes", "1.0")
        assertTrue(!none.canUpdate, "a test runs from no single file")
        assertNull(none.check())
        none.start()
        assertTrue(!none.startAnew())
    }

    @Test
    fun theCommandsThatSignAReleaseReadTheirKeyAlone() {
        val key = ReleaseSigning.newKey()
        assertEquals(key.substringAfter('.'), ReleaseSigning.read("$key\r\n".byteInputStream())?.publicKey)
        for (damaged in listOf("", "x", key.dropLast(1), key.drop(9), key.substringBefore('.') + "." + ReleaseSigning.newKey().substringAfter('.'))) assertNull(ReleaseSigning.read(damaged.byteInputStream()))
    }
}

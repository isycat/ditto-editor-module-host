package toolkit.updates

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How a program tells its releases from others, and which it takes. */
class ReleasesTest {
    private fun version(text: String) = Version.of(text)!!

    @Test
    fun versionsCompareByTheirNumbers() {
        assertTrue(version("1.10.0") > version("1.9.9"))
        assertTrue(version("2") > version("1.99"))
        assertEquals(version("1.4"), version("1.4.0"))
        assertEquals(version("1.4").hashCode(), version("1.4.0").hashCode())
        for (none in listOf("", "1.", ".1", "1.4-beta", "native", "-1", "1..2", "99999999999", "1.４")) assertNull(Version.of(none), none)
    }

    @Test
    fun aTagIsReadAsTheProgramNamesItsReleases() {
        assertEquals("1.4.0", ReleaseFormat().versionOf("release-1.4.0").toString())
        assertEquals("1.4.0", ReleaseFormat("v{version}").versionOf("v1.4.0").toString())
        assertEquals("1.4", ReleaseFormat("editor-{version}-app").versionOf("editor-1.4-app").toString())
        assertNull(ReleaseFormat("v{version}").versionOf("release-1.4.0"))
        assertNull(ReleaseFormat("v{version}").versionOf("v"))
        assertNull(ReleaseFormat("v{version}").versionOf("v1.4.0-rc1"))
        assertFailsWith<IllegalArgumentException> { ReleaseFormat("release") }
        assertFailsWith<IllegalArgumentException> { ReleaseFormat("{version}.{version}") }
    }

    @Test
    fun aConfigNamesARepositoryAndAKey() {
        val key = "a".repeat(128)
        UpdaterConfig("isycat/notes", listOf(key, "b".repeat(128)))
        assertEquals(ReleaseKeys.ISYCAT, UpdaterConfig("isycat/notes").publicKeys, "isycat's, where it names none")
        assertEquals(2, ReleaseKeys.ISYCAT.distinct().size, "one in use, and the next")
        assertFailsWith<IllegalArgumentException> { UpdaterConfig("isycat/notes", emptyList()) }
        assertFailsWith<IllegalArgumentException> { UpdaterConfig("https://github.com/isycat/notes", listOf(key)) }
        assertFailsWith<IllegalArgumentException> { UpdaterConfig("isycat/notes", listOf(key, "04$key")) }
    }

    private fun release(tag: String, more: String = "", assets: String = """{"name":"update.json"}""") = """{"tag_name":"$tag"$more,"assets":[$assets]}"""

    private fun newest(vararg releases: String, format: ReleaseFormat = ReleaseFormat(), than: String = "1.3.0") =
        ReleaseManifest.newer(releases.joinToString(",", "[", "]"), format, version(than)).first.maxByOrNull { it.first }?.second

    @Test
    fun theHighestVersionIsTakenWhicheverCameLast() {
        assertEquals("release-1.10.0", newest(release("release-1.9.1"), release("release-1.10.0"), release("release-1.4.0")))
        assertNull(newest(release("release-1.3.0"), release("release-1.2.9"), release("other-9.0.0")), "nothing newer")
    }

    @Test
    fun aReleaseThatIsNotOutOrHasNoManifestIsPassedOver() {
        assertNull(newest(release("release-2.0.0", ""","draft":true"""), release("release-2.0.1", assets = """{"name":"notes.exe"}"""), release("release-2.0.2", assets = "")))
        assertNull(newest(release("release-2.0.0", ""","prerelease":true""")))
        assertEquals("release-2.0.0", newest(release("release-2.0.0", ""","prerelease":true"""), format = ReleaseFormat(prereleases = true)))
    }

    @Test
    fun whatIsNoListOfReleasesIsAProblemAndNoCrash() {
        for (none in listOf("", "{", "{\"message\":\"Not Found\"}", "<html>")) assertFailsWith<UpdateFailure>(none) { ReleaseManifest.newer(none, ReleaseFormat(), version("1")) }
        for (none in listOf("", "[]", "null")) assertFailsWith<UpdateFailure>(none) { ReleaseManifest.file(none, "notes", version("1.4.0"), "t", "linux-x64", listOf(KEY)) }
    }

    private fun file(json: String = MANIFEST, program: String = "notes", version: String = "1.4.0", system: String = "linux-x64", vararg keys: String = arrayOf(KEY)) =
        ReleaseManifest.file(json, program, version(version), "release-$version", system, keys.toList())

    @Test
    fun aFileSignedWithTheProgramsKeyIsTaken() {
        val file = file()!!
        assertEquals("notes", file.name)
        assertEquals(5, file.size)
        assertNull(file(system = "macos-arm64"), "none for this system")
        assertEquals("notes", file(keys = arrayOf("b".repeat(128), KEY))?.name, "whichever of its keys that is")
    }

    @Test
    fun nothingSignedForAnotherOrChangedSinceIsTaken() {
        fun refused(why: String, take: () -> Unit) { assertFailsWith<UpdateFailure>(why) { take() } }
        refused("another key") { file(keys = arrayOf("b".repeat(128))) }
        refused("another program") { file(program = "ide") }
        refused("another version") { file(version = "1.5.0") }
        refused("a program renamed in the manifest") { file(MANIFEST.replace("\"notes\",\"version\"", "\"ide\",\"version\""), program = "ide") }
        refused("a version raised in the manifest") { file(MANIFEST.replace("1.4.0", "1.5.0"), version = "1.5.0") }
        refused("another system") { file(MANIFEST.replace("linux-x64", "windows-x64"), system = "windows-x64") }
        refused("another size") { file(MANIFEST.replace("\"size\":5", "\"size\":6")) }
        refused("other bytes") { file(MANIFEST.replace("2cf24d", "2cf24e")) }
        refused("another name") { file(MANIFEST.replace("\"name\":\"notes\"", "\"name\":\"other\"")) }
        refused("no signature") { file(MANIFEST.replace(Regex("\"signature\":\"[^\"]*\""), "\"signature\":\"\"")) }
        refused("none at all") { file(MANIFEST.replace(Regex(",\"signature\":\"[^\"]*\""), "")) }
    }

    private companion object {
        // Made once with toolkit-package's sign-release, its private half thrown away: the file's bytes are "hello".
        const val KEY = "cdc3f8b0fcb09d9aab487e2e2342e61d6fe04be417661ebfed8eb51bf5281385de45be4654543926bf30e9f7903771f7c3e5d0418ef647f5f819f15197a68fda"
        const val MANIFEST = """{"program":"notes","version":"1.4.0","files":{"linux-x64":{"name":"notes","size":5,"sha256":"2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824","signature":"oMYwDFt8M21D5WxSZE4QMvd7omZ5yeNns0nehjz1JoDjgzFO09nubsJVAz7zHFHIwbUvI/NAtMBRwbEJ19buTg=="}}}"""
    }
}

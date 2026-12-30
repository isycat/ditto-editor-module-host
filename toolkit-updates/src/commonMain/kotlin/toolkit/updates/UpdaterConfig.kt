package toolkit.updates

/**
 * Where a program's new versions come from, and how it knows them for its own. An [Updater] made with one finds
 * a newer version, checks who signed it and puts it in place; the editor host, given one, also asks the person (docs/updates.md).
 *
 * ```
 * UpdaterConfig("isycat/dittoCODE", publicKeys = listOf("3fa9…", "b07c…"))
 * ```
 *
 * The releases are read without signing in, so [repository] is a public one: of a private one nothing is found, and
 * nothing is asked.
 */
class UpdaterConfig(
    /** The GitHub repository the program's releases are in, as `owner/name`. */
    val repository: String,
    /**
     * The public halves of the keys its releases may be signed with, in hex, as `release-key public` prints them: the one
     * in use, and the next, whose private half is kept away from the first until it is needed. Nothing signed with another
     * key, or with none, is ever installed. A program that carries one alone can never be given another: once that key is
     * lost or stolen, everyone installs the next version by hand (docs/updates.md).
     */
    val publicKeys: List<String>,
    /** How a release of it is told from others, and its version read. */
    val releases: ReleaseFormat = ReleaseFormat(),
    /** The version that runs, as "1.4.0", where it is not the one the program says otherwise ([Updater]; on the host, its About's). One that is no number, as a build's own, is never updated. */
    val version: String? = null,
    /** Where GitHub itself is. */
    val server: ReleaseServer = ReleaseServer.GITHUB,
) {
    init {
        require(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(repository)) { "a repository is named owner/name: \"$repository\"" }
        require(publicKeys.isNotEmpty()) { "a program knows its releases by one public key at least" }
        for (key in publicKeys) require(Regex("[0-9a-fA-F]{128}").matches(key)) { "a release's public key is 128 hex digits" }
    }

    /** With one key alone, which can never be changed for another in the copies people have. */
    @Deprecated("Name the next key too, so that this one can be changed: publicKeys = listOf(…, …)")
    constructor(repository: String, publicKey: String, releases: ReleaseFormat = ReleaseFormat(), version: String? = null, server: ReleaseServer = ReleaseServer.GITHUB) :
        this(repository, listOf(publicKey), releases, version, server)
}

/** How a repository names a program's releases. */
class ReleaseFormat(
    /**
     * A release's tag, with `{version}` where its version stands: `release-{version}`, or `v{version}`, or `editor-{version}`
     * in a repository that releases more than one thing. A tag that is not so is not looked at. Of those that are, the
     * highest version is taken, whichever came last.
     */
    val tag: String = "release-{version}",
    /** The file in each release that says what it holds, for which system, and is signed: what `sign-release` writes. */
    val manifest: String = "update.json",
    /** Whether what GitHub marks as a pre-release is taken too. */
    val prereleases: Boolean = false,
) {
    init {
        require(tag.split(VERSION).size == 2) { "a release's tag has one $VERSION in it: \"$tag\"" }
        require(manifest.isNotEmpty() && '/' !in manifest) { "a release's manifest is one file's name: \"$manifest\"" }
    }

    /** The version in [name], a release's tag; null where that is none of these. */
    fun versionOf(name: String): Version? {
        val (before, after) = tag.split(VERSION)
        if (name.length <= before.length + after.length || !name.startsWith(before) || !name.endsWith(after)) return null
        return Version.of(name.substring(before.length, name.length - after.length))
    }

    private companion object {
        const val VERSION = "{version}"
    }
}

/** Where releases are listed and downloaded from. */
class ReleaseServer(
    /** The address its API answers at. */
    val api: String,
    /** The address its repositories are under. */
    val site: String,
) {
    companion object {
        val GITHUB: ReleaseServer = ReleaseServer("https://api.github.com", "https://github.com")
    }
}

/** A version, as numbers with dots between: 1.10 comes after 1.9, and 1.4 is 1.4.0. */
class Version private constructor(private val text: String, private val parts: List<Int>) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (at in 0 until maxOf(parts.size, other.parts.size)) {
            val difference = parts.getOrElse(at) { 0 }.compareTo(other.parts.getOrElse(at) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is Version && compareTo(other) == 0
    override fun hashCode(): Int = parts.dropLastWhile { it == 0 }.hashCode()
    override fun toString(): String = text

    companion object {
        /** [text] as a version; null where it is anything but numbers with dots between. */
        fun of(text: String): Version? {
            val parts = text.split('.').map { part -> part.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toIntOrNull() ?: return null }
            return Version(text, parts)
        }
    }
}

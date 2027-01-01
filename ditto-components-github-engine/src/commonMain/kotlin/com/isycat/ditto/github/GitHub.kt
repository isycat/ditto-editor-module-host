package com.isycat.ditto.github

/** Where a file is in a repository on GitHub: the repository's [name], `owner/name`, and its [path] there. */
data class GitHubPlace(val name: String, val path: String) {
    /** The directory the file is in, `""` for the top, else ending in `/`. */
    val directory: String get() = path.substring(0, path.lastIndexOf('/') + 1)

    override fun toString() = "$ON_GITHUB$name" + if (path.isEmpty()) "" else "/$path"

    companion object {
        /** The place [text] names, however many slashes, and whichever way they lean, a system's own paths left it with. */
        fun of(text: String): GitHubPlace? {
            val steps = text.replace('\\', '/').takeIf { it.startsWith(SCHEME) }?.removePrefix(SCHEME)?.split('/')?.filter(String::isNotEmpty)
            return steps?.takeIf { it.size >= 2 }?.let { GitHubPlace("${it[0]}/${it[1]}", it.drop(2).joinToString("/")) }
        }

        private const val SCHEME = "github:"
        private const val ON_GITHUB = "github://"
    }
}

/** Whether [place] is in a repository on GitHub, not on this computer. */
fun isOnGitHub(place: String): Boolean = GitHubPlace.of(place) != null

/**
 * The repositories on GitHub worked in here: each one's working copy, kept in [copies] by its name, read and committed
 * through [http] with the access [connection] gets. No git is needed.
 */
class GitHub(private val http: Http, val connection: Connection, private val copies: (name: String) -> KeptCopy) {
    private val opened = mutableMapOf<String, Repository>()

    /** The working copy of the repository [name]; null where it was never connected here. */
    suspend fun repository(name: String): Repository? {
        val key = name.lowercase()
        return opened[key] ?: copies(key).copy()?.link?.let { open(it) }
    }

    /** The working copy of [given], this session given access to it, with GitHub's newer commits where nothing waits here. */
    suspend fun connect(given: Given): Repository {
        connection.connect(given.id)
        val repository = opened[given.name.lowercase()]?.takeIf { it.copy.link.number == given.id }
            ?: open(Link(given.id, given.name, given.branch.ifEmpty { "main" }))
        if (repository.copy.clean) repository.update()
        return repository
    }

    /** Lets go of the repository [name] here, and of the access to it; what is on GitHub stays. Whether GitHub was told. */
    suspend fun disconnect(name: String): Boolean {
        val repository = repository(name) ?: return true
        repository.forget()
        opened -= name.lowercase()
        return connection.disconnect(repository.copy.link.number)
    }

    private suspend fun open(link: Link): Repository {
        val api = GitHubApi(http, link.name) { refused -> connection.access(link.number, refused) }
        return Repository(link, api, copies(link.name.lowercase())).also {
            it.open()
            opened[link.name.lowercase()] = it
        }
    }
}

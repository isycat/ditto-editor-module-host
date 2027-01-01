package com.isycat.ditto.github

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where a working copy and the files read into it are kept between sessions, on the computer or in the browser. */
interface KeptCopy {
    suspend fun copy(): WorkingCopy?

    suspend fun keep(copy: WorkingCopy)

    /** The content [blob] names, where it was read or written before. */
    suspend fun content(blob: String): ByteArray?

    suspend fun keep(blob: String, content: ByteArray)

    /** Lets go of the contents [blobs] name, which nothing in the copy does any more. */
    suspend fun drop(blobs: Set<String>)

    /** Lets go of the copy and of every content read into it. */
    suspend fun forget()
}

/** The working copy of the repository at [link], read from GitHub by [api] and kept in [kept] at each change. */
class Repository(link: Link, internal val api: GitHubApi, private val kept: KeptCopy) {
    private val changing = Mutex()

    /** The working copy as it stands now. */
    var copy: WorkingCopy = WorkingCopy(link)
        private set

    /** Takes up the copy kept, or where there is none reads the branch from GitHub: only the first needs no network. */
    suspend fun open() = changing.withLock {
        val had = kept.copy()?.takeIf { it.link.number == copy.link.number }
        if (had != null) {
            copy = had.copy(link = had.link.copy(name = copy.link.name))
        } else {
            val head = api.head(copy.link.branch)
            keep(copy.copy(base = head, files = head?.let { api.files(api.commit(it).tree) }.orEmpty()))
        }
    }

    private suspend fun keep(changed: WorkingCopy) {
        val before = copy.blobs
        kept.keep(changed)
        copy = changed
        (before - changed.blobs).takeIf { it.isNotEmpty() }?.let { kept.drop(it) }
    }

    /** Changes the copy as [change] says, and keeps it before anything reads it. */
    suspend fun change(change: suspend (WorkingCopy) -> WorkingCopy) = changing.withLock {
        catchUp()
        keep(change(copy))
    }

    /** Takes up what another window of the app kept of the same copy meanwhile, so that neither undoes the other's edits. */
    private suspend fun catchUp() {
        kept.copy()?.takeIf { it.link.number == copy.link.number }?.let { copy = it.copy(link = it.link.copy(name = copy.link.name)) }
    }

    /** What [path] holds now, or as staged, or as committed; null where there is no such file. */
    suspend fun content(path: String): ByteArray? =
        with(copy) { edited[path] ?: staged[path] ?: Edit(files[path]) }.blob?.let { contentOf(it) }

    /** Writes each of [files]: what it holds, or null where it goes. One that holds what is committed is no edit. */
    suspend fun writeContents(files: Map<String, ByteArray?>) = changing.withLock {
        catchUp()
        val blobs = files.mapValues { (_, content) -> content?.let(::blobOf) }
        val known = copy.blobs
        // A content is kept before the copy names it, so a copy never names one that is not there.
        blobs.forEach { (path, blob) -> if (blob != null && blob !in known) kept.keep(blob, checkNotNull(files[path])) }
        keep(blobs.entries.fold(copy) { now, (path, blob) -> now.write(path, blob) })
    }

    /** Commits what is staged on the branch; [GitHubFailure.Moved] where it has commits this copy does not have. */
    suspend fun commit(message: String) = change { committed(it, message) }

    /** [copy] with what is staged in it committed on its branch, and a merge finished. */
    internal suspend fun committed(copy: WorkingCopy, message: String): WorkingCopy {
        val merging = copy.merging
        check((copy.staged.isNotEmpty() || merging != null) && copy.conflicts.isEmpty()) { "nothing is ready to commit" }
        val there = buildMap {
            copy.staged.forEach { (path, edit) -> edit.blob?.takeIf { it in merging?.there.orEmpty() }?.let { put(path, it) } }
        }
        val contents = (copy.staged - there.keys).mapValues { (_, edit) -> edit.blob?.let { contentOf(it) } }
        val on = copy.base
        val made = if (on != null) {
            api.commit(copy.link.branch, on, contents, message, listOfNotNull(merging?.commit), there)
        } else {
            val (path, content) = contents.entries.first { it.value != null }
            val first = api.start(copy.link.branch, path, checkNotNull(content), message)
            (contents - path).filterValues { it != null }.ifEmpty { null }?.let { api.commit(copy.link.branch, first.sha, it, message) }
                ?: first
        }
        return copy.copy(base = made.sha, files = api.files(made.tree), staged = emptyMap(), merging = null, reverting = null)
    }

    /**
     * Brings the branch's newer commits into the copy. A file changed on one side alone is as that side has it; one
     * changed on both, and not to the same, waits in [WorkingCopy.conflicts] for a side to be chosen, this one's edit
     * standing until then.
     */
    suspend fun update() = changing.withLock {
        catchUp()
        val head = api.head(copy.link.branch) ?: return@withLock
        if (head == copy.base) return@withLock
        val files = api.files(api.commit(head).tree)
        val changedThere = (files.keys + copy.files.keys).filterTo(mutableSetOf()) { files[it] != copy.files[it] }
        val here = copy.staged + copy.edited
        val there = here.keys.filter { it in changedThere }.associateWith { Edit(files[it]) }
        val same = there.filter { (path, edit) -> here.getValue(path) == edit }.keys
        keep(
            copy.copy(
                base = head,
                files = files,
                staged = copy.staged - there.keys,
                edited = copy.edited + there.keys.associateWith(here::getValue) - same,
                conflicts = copy.conflicts - changedThere + (there - same),
            ),
        )
    }

    /** At least the [count] newest commits of the branch as far as this copy has it, and whether there are more; asked of GitHub. */
    suspend fun history(count: Int): Pair<List<Commit>, Boolean> {
        val base = copy.base ?: return emptyList<Commit>() to false
        val commits = mutableListOf<Commit>()
        var page = 1
        var full: Boolean
        do {
            val some = api.commits(base, HISTORY_PAGE, page++)
            commits += some
            full = some.size == HISTORY_PAGE
        } while (full && commits.size < count)
        // The first commit of all has none before it.
        return commits to (full && commits.last().parents.isNotEmpty())
    }

    /** Lets go of the copy, on this computer or in this browser; GitHub's files stay. */
    suspend fun forget() = changing.withLock { kept.forget() }

    internal suspend fun contentOf(blob: String): ByteArray = kept.content(blob) ?: api.content(blob).also { kept.keep(blob, it) }

    private companion object {
        const val HISTORY_PAGE = 50
    }
}

/** The requests a browser sends one server side by side; more would only wait. */
private const val AT_ONCE = 6

/** The text [path] holds now; null where there is no such file. */
suspend fun Repository.read(path: String): String? = content(path)?.decodeToString()

/** What each of [paths] holds now, those that are there: what was not read before is asked of GitHub side by side. */
suspend fun Repository.read(paths: Collection<String>): Map<String, String> = coroutineScope {
    paths.chunked(AT_ONCE).flatMap { some ->
        some.map { path -> async { read(path)?.let { path to it } } }.awaitAll()
    }.filterNotNull().toMap()
}

/** The text [path] held when it was last committed or read from GitHub; null where there was no such file. */
suspend fun Repository.committed(path: String): String? = copy.files[path]?.let { contentOf(it) }?.decodeToString()

/** The text of the other side of [path] while a side is to be chosen for it; null where it is gone there. */
suspend fun Repository.theirs(path: String): String? = copy.conflicts[path]?.blob?.let { contentOf(it) }?.decodeToString()

/** How many commits the branch on GitHub has that this copy does not have. */
suspend fun Repository.behind(): Int {
    val head = api.head(copy.link.branch) ?: return 0
    val base = copy.base ?: return 1
    return if (head == base) 0 else api.beside(base, head).ahead
}

/** Writes each of [files]: its text, or null where it goes. */
suspend fun Repository.write(files: Map<String, String?>) = writeContents(files.mapValues { it.value?.encodeToByteArray() })

/** The files the commit [sha] changed. */
suspend fun Repository.changed(sha: String): List<Changed> = api.changed(sha)

/** What [path] held in the commit [sha]; null where it was not there. */
suspend fun Repository.read(path: String, sha: String): String? = api.text(path, sha)

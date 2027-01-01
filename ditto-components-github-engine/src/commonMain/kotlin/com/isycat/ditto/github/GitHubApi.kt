package com.isycat.ditto.github

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlin.io.encoding.Base64

/** Why GitHub did not do what was asked. */
sealed class GitHubFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No answer came; what was changed is still in the working copy. */
    class Offline(cause: Throwable) : GitHubFailure("GitHub cannot be reached", cause)

    /** There is no access now, or it ended: the person connects again. */
    class SignedOut : GitHubFailure("access to GitHub has ended")

    /** GitHub keeps the person from it, or there is no such thing. */
    class NotAllowed : GitHubFailure("GitHub gives no access to this")

    /** GitHub asks to wait before asking more. */
    class TooMany : GitHubFailure("GitHub asks to wait")

    /** The branch has commits this working copy does not have yet. */
    class Moved : GitHubFailure("the branch has newer commits")

    /** Edits here, or a merge not finished, stand in the way: they are committed or discarded first. */
    class NotCommitted : GitHubFailure("there are changes not committed")

    /** The branch has commits that the one worked on does not have. */
    class NotMerged : GitHubFailure("the branch is not merged")

    /** The files that GitHub runs as workflows are changed by it, which needs a permission the app never asks for. */
    class Workflows : GitHubFailure("GitHub keeps apps from changing workflows")

    /** There is a branch or tag of that name already, or GitHub takes no such name. */
    class NameTaken : GitHubFailure("the name is taken")

    /** A side is to be chosen for each file changed on both sides before this. */
    class SideToChoose : GitHubFailure("there are conflicts")

    /** Nothing is staged to commit. */
    class NothingStaged : GitHubFailure("nothing is staged")

    /** GitHub answered [status] where none of the above says why. */
    class Unexpected(val status: Int) : GitHubFailure("GitHub answered $status")
}

/** A commit in a repository. */
data class Commit(val sha: String, val tree: String, val parents: List<String>, val author: String, val date: String, val message: String)

/** Files changed by a commit: how, where, and where from. */
data class Changed(val path: String, val how: How, val from: String? = null) {
    enum class How { ADDED, MODIFIED, REMOVED, RENAMED }
}

/**
 * GitHub's requests on the repository [name] (`owner/name`), with the access [token] gives: another than the one it is
 * told GitHub refused, if any. It fails with [GitHubFailure.SignedOut] where there is none.
 */
class GitHubApi(
    private val http: Http,
    val name: String,
    private val api: String = "https://api.github.com",
    private val token: suspend (refused: String?) -> String,
) {
    /** The commit [branch] stands at; null where the repository has no commit yet. */
    suspend fun head(branch: String): String? = ask("GET", "git/ref/heads/${escaped(branch)}", empty = setOf(EMPTY))
        ?.let { JSON.decodeFromString<Ref>(it).target.sha }

    suspend fun commit(sha: String): Commit = read<GitCommit>("git/commits/$sha").let {
        Commit(it.sha, it.tree.sha, it.parents.map(Sha::sha), it.author.name, it.author.date, it.message)
    }

    /** Every file of the tree [sha]: its blob by its path. */
    suspend fun files(sha: String): Map<String, String> {
        val tree = read<Tree>("git/trees/$sha?recursive=1")
        if (!tree.truncated) return tree.tree.blobs("")
        // GitHub cuts a listing past its limit: then each directory is listed by itself.
        val top = read<Tree>("git/trees/$sha").tree
        return top.blobs("") +
            top.filter { it.type == TREE }.flatMap { folder -> files(folder.sha).map { (path, blob) -> "${folder.path}/$path" to blob } }
    }

    private fun List<Entry>.blobs(under: String) = filter { it.type == BLOB }.associate { under + it.path to it.sha }

    /** What [blob] names. */
    suspend fun content(blob: String): ByteArray = BROKEN_LINES.decode(read<Blob>("git/blobs/$blob").content)

    /** The commits before and with [from], the newest first: [count] of them on [page], counted from 1. */
    suspend fun commits(from: String, count: Int, page: Int): List<Commit> =
        read<List<ListedCommit>>("commits?sha=${escaped(from)}&per_page=$count&page=$page").map(ListedCommit::commit)

    /** Has [branch] stand at [sha], which is to have all its commits: else [GitHubFailure.Moved]. */
    suspend fun move(branch: String, sha: String) {
        val move = buildJsonObject {
            put("sha", JsonPrimitive(sha))
            put("force", JsonPrimitive(false))
        }
        ask("PATCH", "git/refs/heads/${escaped(branch)}", move, refused = { if (it == INVALID) GitHubFailure.Moved() else null })
    }

    /** The files the commit [sha] changed from its first parent. */
    suspend fun changed(sha: String): List<Changed> = everyPage { page ->
        read<ListedCommit>("commits/$sha?per_page=$PAGE&page=$page").files.map {
            Changed(it.path, HOW[it.status] ?: Changed.How.MODIFIED, it.from)
        }
    }

    /**
     * Writes a commit of [changes], each file's new content or null where it goes, on the commit [on], and has [branch]
     * stand at it. The blobs [there] names, by path, GitHub has already. Where the branch has moved on from [on], nothing changes and [GitHubFailure.Moved] says so.
     */
    suspend fun commit(
        branch: String,
        on: String,
        changes: Map<String, ByteArray?>,
        message: String,
        alsoOn: List<String> = emptyList(),
        there: Map<String, String> = emptyMap(),
    ): Commit {
        // Where the branch has moved already, nothing is sent; where it moves meanwhile, GitHub refuses the last step.
        if (head(branch) != on) throw GitHubFailure.Moved()
        val entries = changes.map { (path, content) -> entry(path, content) } + there.map { (path, blob) -> entryOf(path, blob) }
        val before = commit(on).tree
        // A merge that keeps every file as it is here has the same files as before.
        val made = if (entries.isEmpty()) {
            before
        } else {
            val tree = buildJsonObject {
                put("base_tree", JsonPrimitive(before))
                put("tree", buildJsonArray { entries.forEach(::add) })
            }
            JSON.decodeFromString<Sha>(post("git/trees", tree)).sha
        }
        val commit = buildJsonObject {
            put("message", JsonPrimitive(message))
            put("tree", JsonPrimitive(made))
            put("parents", buildJsonArray { (listOf(on) + alsoOn).forEach { add(JsonPrimitive(it)) } })
        }
        val written = JSON.decodeFromString<Sha>(post("git/commits", commit)).sha
        move(branch, written)
        return commit(written)
    }

    /** The first commit of a repository that has none, one file: GitHub takes no other there. */
    suspend fun start(branch: String, path: String, content: ByteArray, message: String): Commit {
        val file = buildJsonObject {
            put("message", JsonPrimitive(message))
            put("branch", JsonPrimitive(branch))
            put("content", JsonPrimitive(Base64.encode(content)))
        }
        ask("PUT", "contents/${escaped(path)}", file)
        return commit(head(branch) ?: throw GitHubFailure.Unexpected(EMPTY))
    }

    /** [path] in a tree holding [content]. A text goes along with the tree; anything else GitHub takes beforehand, by itself. */
    private suspend fun entry(path: String, content: ByteArray?): JsonElement {
        val text = content?.let(::textIn)
        val blob = if (content == null || text != null) null else JSON.decodeFromString<Sha>(post("git/blobs", encoded(content))).sha
        return entryOf(path, blob, text)
    }

    private fun entryOf(path: String, blob: String?, text: String? = null) = buildJsonObject {
        put("path", JsonPrimitive(path))
        put("mode", JsonPrimitive("100644"))
        put("type", JsonPrimitive(BLOB))
        if (text != null) put("content", JsonPrimitive(text)) else put("sha", JsonPrimitive(blob))
    }

    private fun encoded(content: ByteArray) = buildJsonObject {
        put("content", JsonPrimitive(Base64.encode(content)))
        put("encoding", JsonPrimitive("base64"))
    }

    private suspend inline fun <reified T> read(path: String): T = try {
        JSON.decodeFromString<T>(checkNotNull(ask("GET", path)))
    } catch (_: SerializationException) {
        throw GitHubFailure.Unexpected(OK)
    }

    private suspend fun post(path: String, body: JsonElement): String = checkNotNull(ask("POST", path, body))

    /** GitHub's answer to a request on the repository; null where it is one of [empty], a failure [refused] or else its status names. */
    internal suspend fun ask(
        method: String,
        path: String,
        body: JsonElement? = null,
        accept: String = "application/vnd.github+json",
        empty: Set<Int> = emptySet(),
        refused: (Int) -> GitHubFailure? = { null },
    ): String? {
        suspend fun answer(token: String): Answer = try {
            val headers = mapOf("Authorization" to "Bearer $token", "Accept" to accept, "X-GitHub-Api-Version" to VERSION)
            http.send(method, "$api/repos/$name/$path".trimEnd('/'), headers, body?.let { JSON.encodeToString(it) })
        } catch (away: Unreachable) {
            throw GitHubFailure.Offline(away)
        }
        val held = token(null)
        // A token ends before its time where the access it was made of was renewed: another is asked for once, no more.
        val answer = answer(held).let { if (it.status == UNAUTHORIZED) answer(token(held)) else it }
        return when (answer.status) {
            in OK until REDIRECTED -> answer.body
            in empty -> null
            else -> throw if (WORKFLOWS in answer.body) GitHubFailure.Workflows() else refused(answer.status) ?: failure(answer)
        }
    }

    private fun failure(answer: Answer): GitHubFailure = when (answer.status) {
        UNAUTHORIZED -> GitHubFailure.SignedOut()
        TOO_MANY -> GitHubFailure.TooMany()
        FORBIDDEN -> if ("rate limit" in answer.body) GitHubFailure.TooMany() else GitHubFailure.NotAllowed()
        MISSING -> GitHubFailure.NotAllowed()
        else -> GitHubFailure.Unexpected(answer.status)
    }

    @Serializable
    private class Blob(val content: String)

    @Serializable
    private class Sha(val sha: String)

    @Serializable
    private class Ref(@SerialName("object") val target: Sha)

    @Serializable
    private class Person(val name: String = "", val date: String = "")

    @Serializable
    private class GitCommit(val sha: String, val tree: Sha, val parents: List<Sha>, val author: Person, val message: String)

    @Serializable
    private class Told(val tree: Sha, val author: Person, val message: String)

    @Serializable
    private class ListedFile(
        @SerialName("filename") val path: String,
        val status: String,
        @SerialName("previous_filename") val from: String? = null,
    )

    @Serializable
    private class ListedCommit(val sha: String, val commit: Told, val parents: List<Sha>, val files: List<ListedFile> = emptyList()) {
        fun commit() = Commit(sha, commit.tree.sha, parents.map(Sha::sha), commit.author.name, commit.author.date, commit.message)
    }

    @Serializable
    private class Entry(val path: String, val type: String, val sha: String)

    @Serializable
    private class Tree(val tree: List<Entry>, val truncated: Boolean = false)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        val HOW = mapOf("added" to Changed.How.ADDED, "removed" to Changed.How.REMOVED, "renamed" to Changed.How.RENAMED)

        /** GitHub breaks what it encodes into lines. */
        val BROKEN_LINES = Base64.Mime
        const val VERSION = "2022-11-28"
        const val BLOB = "blob"
        const val TREE = "tree"

        /** What GitHub names the permission in a refusal. */
        const val WORKFLOWS = "`workflows` permission"
        const val OK = 200
        const val REDIRECTED = 300
        const val UNAUTHORIZED = 401
        const val FORBIDDEN = 403
        const val EMPTY = 409
        const val TOO_MANY = 429
    }
}

/** What stands in an address as it is (RFC 3986), and the slash between its steps. */
private val AS_IT_IS = (('a'..'z') + ('A'..'Z') + ('0'..'9') + "-._~/".toList()).toSet()

/** [text] as a step or more of an address, its slashes kept. */
internal fun escaped(text: String): String = buildString {
    text.encodeToByteArray().forEach { byte ->
        val char = byte.toInt().toChar()
        if (char in AS_IT_IS) {
            append(char)
        } else {
            append('%').append(byte.toHexString(HexFormat.UpperCase))
        }
    }
}

/** What [read] gives of each page of a list, from the first on, until one is not full. */
internal inline fun <T> everyPage(read: (Int) -> List<T>): List<T> = buildList {
    var page = 1
    do {
        val some = read(page++)
        addAll(some)
    } while (some.size == PAGE)
}

/** GitHub's own most for a page of a list. */
internal const val PAGE = 100

/** GitHub's status for what it is asked to make or change and will not. */
internal const val INVALID = 422

/** GitHub's status for what is not there, or is not told to be. */
private const val MISSING = 404

/** The text of [path] in the commit or branch [at]; null where it has no such file. */
internal suspend fun GitHubApi.text(path: String, at: String): String? = ask(
    "GET",
    "contents/${escaped(path)}?ref=${escaped(at)}",
    accept = "application/vnd.github.raw+json",
    empty = setOf(MISSING),
)

package com.isycat.ditto.github

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64

/** A repository on a stand-in for GitHub, answering the requests [GitHubApi] makes as GitHub's documentation says it does. */
class StandInGitHub : Http {
    private class Made(val tree: Map<String, String>, val parents: List<String>, val message: String)

    private val blobs = mutableMapOf<String, ByteArray>()
    private val trees = mutableMapOf<String, Map<String, String>>()
    private val commits = mutableMapOf<String, Made>()
    val branches = mutableMapOf<String, String>()
    val tags = mutableMapOf<String, String>()
    val asked = mutableListOf<String>()
    var away = false
    var signedIn = true

    private var made = 0

    private fun name(kind: String) = "$kind${++made}"

    private fun blob(content: ByteArray) = blobOf(content).also { blobs[it] = content }

    private fun tree(files: Map<String, String>) = name("tree").also { trees[it] = files }

    /** Commits [changes] on [branch] as somebody else would. */
    fun commit(changes: Map<String, String?>, branch: String = "main"): String {
        val on = branches[branch]
        val files =
            on?.let { commits.getValue(it).tree }.orEmpty() +
                changes.filterValues { it != null }.mapValues { blob(it.value!!.encodeToByteArray()) }
        val sha = name("commit")
        commits[sha] = Made(files - changes.filterValues { it == null }.keys, listOfNotNull(on), "theirs")
        branches[branch] = sha
        return sha
    }

    fun files(branch: String = "main") = commits.getValue(branches.getValue(branch)).tree.mapValues {
        blobs.getValue(it.value).decodeToString()
    }

    fun content(path: String, branch: String = "main") = blobs.getValue(commits.getValue(branches.getValue(branch)).tree.getValue(path))

    fun message(branch: String = "main") = commits.getValue(branches.getValue(branch)).message

    fun parents(branch: String = "main") = commits.getValue(branches.getValue(branch)).parents

    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): Answer {
        if (away) throw Unreachable()
        val path = url.substringAfter("/repos/somebody/part").removePrefix("/")
        asked += "$method $path"
        if (!signedIn) return Answer(401, "")
        if (path.isEmpty()) return Answer(200, """{"default_branch":"main"}""")
        val said = body?.let { Json.parseToJsonElement(it).jsonObject }.orEmpty()
        val last = path.substringAfterLast('/').substringBefore('?')
        if (path.startsWith("branches") || path.startsWith("tags?") || path.startsWith("git/refs")) return named(method, path, said)
        if (method == "GET" && path.startsWith("commits?sha=")) return Answer(200, history(path))
        if (method == "GET" && path.startsWith("contents/")) {
            val (file, at) = path.removePrefix("contents/").split("?ref=")
            return commits.getValue(at).tree[file]?.let { Answer(200, blobs.getValue(it).decodeToString()) } ?: Answer(404, "")
        }
        return when ("$method ${path.substringBeforeLast('/')}") {
            "GET commits" -> Answer(200, listed(branches[last] ?: tags[last] ?: last))
            "GET git/ref/heads" -> when {
                branches.isEmpty() -> Answer(409, "")
                else -> branches[last]?.let { Answer(200, """{"object":{"sha":"$it"}}""") } ?: Answer(404, "")
            }
            "GET compare" -> last.split("...").let { (base, head) -> Answer(200, beside(base, head)) }
            "GET git/commits" -> Answer(200, commit(last))
            "GET git/trees" -> Answer(200, """{"truncated":false,"tree":[${entries(trees.getValue(last))}]}""")
            "GET git/blobs" -> Answer(
                200,
                """{"content":"${Base64.Mime.encode(blobs.getValue(last)).replace("\r\n", "\\n")}","encoding":"base64"}""",
            )
            "POST git" -> Answer(
                201,
                when (last) {
                    "trees" -> newTree(JsonObject(said))
                    "blobs" -> sha(blob(Base64.decode(said.getValue("content").jsonPrimitive.content)))
                    else -> newCommit(JsonObject(said))
                },
            )
            "PUT contents" -> {
                commit(mapOf(last to Base64.decode(said.getValue("content").jsonPrimitive.content).decodeToString()))
                Answer(201, "{}")
            }
            else -> Answer(404, "")
        }
    }

    private fun workflows(sha: String) = commits.getValue(sha).tree.filterKeys { it.startsWith(".github/workflows/") }

    /** What GitHub does with branches and tags. */
    private fun named(method: String, path: String, said: Map<String, JsonElement>): Answer {
        val name = path.substringAfterLast('/')
        val refs = if (path.startsWith("tags") || "/tags/" in path) tags else branches
        fun told(key: String) = said.getValue(key).jsonPrimitive.content
        when {
            method == "GET" -> return Answer(
                200,
                refs.entries.joinToString(",", "[", "]") { (name, sha) -> """{"name":"$name","commit":{"sha":"$sha"}}""" },
            )
            method == "DELETE" -> refs.remove(name) ?: return Answer(422, "")
            method == "PATCH" -> {
                if (workflows(branches.getValue(name)) != workflows(told("sha"))) return Answer(403, """{"message":"$REFUSED"}""")
                if (branches[name] !in before(told("sha"))) return Answer(422, """{"message":"Update is not a fast forward"}""")
                branches[name] = told("sha")
            }
            path.endsWith("/rename") -> {
                val from = path.removeSurrounding("branches/", "/rename")
                if (told("new_name") in branches) return Answer(422, "")
                branches[told("new_name")] = checkNotNull(branches.remove(from))
            }
            else -> {
                val made = if (told("ref").startsWith("refs/tags/")) tags else branches
                val new = told("ref").substringAfter("refs/").substringAfter('/')
                if (new in made) return Answer(422, """{"message":"Reference already exists"}""")
                made[new] = told("sha")
            }
        }
        return Answer(200, "{}")
    }

    private fun history(path: String): String {
        val from = path.substringAfter("sha=").substringBefore('&')
        val page = path.substringAfter("&page=").toInt()
        val count = path.substringAfter("per_page=").substringBefore('&').toInt()
        val newestFirst = before(from).sortedByDescending { it.removePrefix("commit").toInt() }
        return newestFirst.drop((page - 1) * count).take(count).joinToString(",", "[", "]", transform = ::listed)
    }

    private fun listed(sha: String): String = commits.getValue(sha).let { commit ->
        val before = commit.parents.firstOrNull()?.let { commits.getValue(it).tree }.orEmpty()
        val files = (before.keys + commit.tree.keys).filter { before[it] != commit.tree[it] }.joinToString {
            val how = if (it !in before) {
                "added"
            } else if (it !in commit.tree) {
                "removed"
            } else {
                "modified"
            }
            """{"filename":"$it","status":"$how"}"""
        }
        """{"sha":"$sha","parents":[${commit.parents.joinToString { """{"sha":"$it"}""" }}],"files":[$files],
            "commit":{"tree":{"sha":"${tree(
            commit.tree,
        )}"},"author":{"name":"Somebody","date":"2026-01-01T00:00:00Z"},"message":${JsonPrimitive(commit.message)}}}"""
    }

    /** The commit [sha] and all before it. */
    private fun before(sha: String): Set<String> = commits.getValue(sha).parents.flatMapTo(mutableSetOf(sha), ::before)

    private fun beside(base: String, head: String): String {
        val common = (before(base) intersect before(head)).maxBy { it.removePrefix("commit").toInt() }
        return """{"ahead_by":${(before(head) - before(base)).size},"merge_base_commit":{"sha":"$common"}}"""
    }

    private fun entries(files: Map<String, String>) =
        files.entries.joinToString { (path, sha) -> """{"path":"$path","type":"blob","sha":"$sha"}""" }

    private fun commit(sha: String): String = commits.getValue(sha).let { commit ->
        """{"sha":"$sha","tree":{"sha":"${tree(commit.tree)}"},"parents":[${commit.parents.joinToString { """{"sha":"$it"}""" }}],
            "author":{"name":"Somebody","date":"2026-01-01T00:00:00Z"},"message":${JsonPrimitive(commit.message)}}"""
    }

    private fun newTree(said: JsonObject): String {
        val changes = said.getValue("tree").jsonArray.map { it.jsonObject }
        val base = trees.getValue(said.getValue("base_tree").jsonPrimitive.content)
        val gone = changes.filter { it["sha"] == JsonNull }.map { it.getValue("path").jsonPrimitive.content }
        val held = (changes - changes.filter { it["sha"] == JsonNull }.toSet()).associate { change ->
            val blob = change["content"]?.jsonPrimitive?.contentOrNull?.let { blob(it.encodeToByteArray()) }
            change.getValue("path").jsonPrimitive.content to (blob ?: change.getValue("sha").jsonPrimitive.content)
        }
        return sha(tree(base - gone.toSet() + held))
    }

    private fun newCommit(said: JsonObject): String {
        val sha = name("commit")
        val parents = said.getValue("parents").jsonArray.map { it.jsonPrimitive.content }
        commits[sha] =
            Made(trees.getValue(said.getValue("tree").jsonPrimitive.content), parents, said.getValue("message").jsonPrimitive.content)
        return sha(sha)
    }

    private fun sha(sha: String) = buildJsonObject { put("sha", JsonPrimitive(sha)) }.toString()
}

/** What GitHub says to an app that would change a workflow and may not. */
private const val REFUSED = "refusing to allow a GitHub App to create or update workflow without `workflows` permission"

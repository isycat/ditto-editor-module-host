package com.isycat.ditto.github

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A branch or tag by its [name], and the commit it stands at. */
data class Named(val name: String, val sha: String)

/** Two commits beside each other: the newest both have, and how many the second has that the first does not. */
internal data class Beside(val common: String, val ahead: Int)

/** The commits [ours] and [theirs] beside each other; it fails with [GitHubFailure.NotAllowed] where they share none. */
internal suspend fun GitHubApi.beside(ours: String, theirs: String): Beside =
    JSON.decodeFromString<Compared>(got("compare/$ours...$theirs?per_page=1")).let { Beside(it.common.sha, it.ahead) }

internal suspend fun GitHubApi.branches(): List<Named> = named("branches")

internal suspend fun GitHubApi.tags(): List<Named> = named("tags")

private suspend fun GitHubApi.named(kind: String) = everyPage { page ->
    JSON.decodeFromString<List<Listed>>(got("$kind?per_page=$PAGE&page=$page")).map { Named(it.name, it.commit.sha) }
}

internal suspend fun GitHubApi.defaultBranch(): String = JSON.decodeFromString<Told>(got("")).main

/** The commit [name] stands for: a branch, a tag or a commit's own. */
internal suspend fun GitHubApi.commitAt(name: String): String = JSON.decodeFromString<Sha>(got("commits/${escaped(name)}")).sha

/** Makes the branch [name] at the commit [at]; [GitHubFailure.NameTaken] where there is one. */
internal suspend fun GitHubApi.makeBranch(name: String, at: String) = make("refs/heads/$name", at)

internal suspend fun GitHubApi.makeTag(name: String, at: String) = make("refs/tags/$name", at)

private suspend fun GitHubApi.make(ref: String, at: String) {
    ask("POST", "git/refs", JsonObject(mapOf("ref" to JsonPrimitive(ref), "sha" to JsonPrimitive(at))), refused = ::taken)
}

internal suspend fun GitHubApi.deleteBranch(name: String) {
    ask("DELETE", "git/refs/heads/${escaped(name)}")
}

internal suspend fun GitHubApi.deleteTag(name: String) {
    ask("DELETE", "git/refs/tags/${escaped(name)}")
}

/** Renames a branch, and GitHub has the pull requests of the old name follow. */
internal suspend fun GitHubApi.renameBranch(name: String, to: String) {
    ask("POST", "branches/${escaped(name)}/rename", JsonObject(mapOf("new_name" to JsonPrimitive(to))), refused = ::taken)
}

private fun taken(status: Int) = if (status == INVALID) GitHubFailure.NameTaken() else null

private suspend fun GitHubApi.got(path: String) = checkNotNull(ask("GET", path))

private val JSON = Json { ignoreUnknownKeys = true }

@Serializable
private class Told(@SerialName("default_branch") val main: String)

@Serializable
private class Sha(val sha: String)

@Serializable
private class Listed(val name: String, val commit: Sha)

@Serializable
private class Compared(@SerialName("ahead_by") val ahead: Int, @SerialName("merge_base_commit") val common: Sha)

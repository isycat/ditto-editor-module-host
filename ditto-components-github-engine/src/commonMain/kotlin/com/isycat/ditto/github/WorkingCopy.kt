package com.isycat.ditto.github

import kotlinx.serialization.Serializable

/** Where a project is on GitHub: the repository's [number], which stays when it is renamed, its [name] and the [branch]. */
@Serializable
data class Link(val number: Long, val name: String, val branch: String)

/** A file changed: [blob] names what it holds now, null where it is gone. */
@Serializable
data class Edit(val blob: String?)

/**
 * A merge not finished: the [branch] merged in, the [commit] it stood at, and the blobs of its that are on GitHub [there],
 * which need not be sent again.
 */
@Serializable
data class Merging(val branch: String, val commit: String, val there: Set<String> = emptySet())

/**
 * A repository's files as a person has them open: as they stand in the commit [base], [staged] to be committed, and as
 * [edited] since, each only where it differs from the one before. Nothing in it is a credential, so it is kept between
 * sessions as it is ([KeptCopy]) and no edit is lost before it is committed.
 */
@Serializable
data class WorkingCopy(
    val link: Link,
    val base: String? = null,
    val files: Map<String, String> = emptyMap(),
    val staged: Map<String, Edit> = emptyMap(),
    val edited: Map<String, Edit> = emptyMap(),
    /** The files changed on both sides, here and on GitHub or in the branch merged in, each with what it holds there: a side is to be chosen. */
    val conflicts: Map<String, Edit> = emptyMap(),
    val merging: Merging? = null,
    /** The commit being taken back, while a side is still to be chosen or committed for it. */
    val reverting: String? = null,
) {
    /** The paths of the files there are now. */
    val paths: Set<String>
        get() = files.keys.filterTo(mutableSetOf()) { (edited[it] ?: staged[it])?.let { edit -> edit.blob != null } ?: true } +
            (staged + edited).filterValues { it.blob != null }.keys

    /** Every blob this copy names. */
    val blobs: Set<String>
        get() = files.values.toSet() + (staged.values + edited.values + conflicts.values).mapNotNull(Edit::blob)

    val clean: Boolean get() = staged.isEmpty() && edited.isEmpty() && conflicts.isEmpty() && !unfinished

    /** Whether a merge or a revert waits to be finished by a commit. */
    val unfinished: Boolean get() = merging != null || reverting != null

    /** [path] holding [blob] now, null where it goes; one that holds what is staged, or else committed, is no edit. */
    fun write(path: String, blob: String?): WorkingCopy {
        val stands = staged[path]?.blob ?: files[path].takeIf { path !in staged }
        return copy(edited = if (stands == blob) edited - path else edited + (path to Edit(blob)))
    }

    fun stage(paths: Collection<String>): WorkingCopy {
        val moved = edited.filterKeys { it in paths && it !in conflicts }
        return copy(staged = staged + moved, edited = edited - moved.keys)
    }

    /** Takes [paths] out of what is to be committed; what they hold stays edited. */
    fun unstage(paths: Collection<String>): WorkingCopy {
        val back = staged.filterKeys { it in paths }
        return copy(staged = staged - back.keys, edited = back + edited)
    }

    fun discard(paths: Collection<String>): WorkingCopy = copy(edited = edited - paths.toSet(), conflicts = conflicts - paths.toSet())

    /** Keeps this side of [path], or where not [ours], the other. */
    fun resolve(path: String, ours: Boolean): WorkingCopy = when {
        path !in conflicts -> this
        ours -> copy(conflicts = conflicts - path)
        else -> copy(conflicts = conflicts - path, staged = staged - path).write(path, conflicts.getValue(path).blob)
    }

    /** The copy on [branch], standing at [commit] with [files], the edits brought along; null where one is of a file that differs there. */
    fun movedTo(branch: String, commit: String, files: Map<String, String>): WorkingCopy? {
        if (conflicts.isNotEmpty() || unfinished) return null
        if ((staged.keys + edited.keys).any { files[it] != this.files[it] }) return null
        return copy(link = link.copy(branch = branch), base = commit, files = files)
    }

    /**
     * This copy, which has no edits, with what changed between the files [from] and [to] staged. A file that is neither
     * as in the one nor as in the other waits for a side to be chosen, this one's standing until then.
     */
    fun taking(from: Map<String, String>, to: Map<String, String>): WorkingCopy {
        val changed = (from.keys + to.keys).filter { from[it] != to[it] && files[it] != to[it] }
        val (taken, both) = changed.partition { files[it] == from[it] }
        return copy(staged = taken.associateWith { Edit(to[it]) }, conflicts = both.associateWith { Edit(to[it]) })
    }

    /** The copy as the commit it stands on has it: every edit is gone, and a merge or revert with them. */
    fun undone(): WorkingCopy = copy(staged = emptyMap(), edited = emptyMap(), conflicts = emptyMap(), merging = null, reverting = null)
}

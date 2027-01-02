package com.isycat.ditto.github.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto.github.Repository

/** An open document as git sees it. What a program gives for one document is equal each time, and read as state. */
interface GitDocument {
    val title: String

    /** Whether it has changes that are not saved. */
    val dirty: Boolean

    /** Where it is saved: a path, or a place on GitHub ([com.isycat.ditto.github.GitHubPlace]); null where it is nowhere. */
    val place: String?

    /** The place of the own file of the project it is, or is a piece of; null where it is a file by itself, which git's panel leaves alone. */
    val project: String?
}

/** An open project in a repository: the place of its own file and that file's name, its directory, and the repository's top. */
data class GitProject(val rootFile: String, val projectDir: String, val rootFileName: String, val repoRoot: String)

/**
 * What a changed file is to the person: its [name] and the [icon] and word ([about]) of what it is. [what] is the program's
 * own, which it knows the thing by again when it is picked ([GitProgram.select]). [told] is whether the program can say what
 * changed in such a file ([GitProgram.changes]); where it can't, its row in the panel does not unfold.
 */
class GitItem(val name: String, val about: String, val icon: ImageVector, val what: Any? = null, val told: Boolean = true)

/** A value that differs between two versions of a file, each side as the person reads it; null on the side without it. */
data class GitValueChange(val name: String, val before: String?, val after: String?)

/** A document could not be saved: why, as the person is told it. */
class GitSaveFailed(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What the program around the git panel is and does. All of it is called on the interface's thread, and its values are read as state. */
interface GitProgram {
    /** Its name, as the person is told who asks. */
    val name: String

    val documents: List<GitDocument>

    /** The document in front, whose project the panel shows. */
    val front: GitDocument?

    /** Saves [document] where it is. Throws [GitSaveFailed]. */
    suspend fun save(document: GitDocument)

    /** Reads the open documents of the repository at [repoRoot] again, which git changed under them; what went wrong, or null. */
    suspend fun reload(repoRoot: String): String?

    /** Tells the person [text], which went well. */
    fun tell(text: String)

    /** Whether the git panel is open, and not folded. */
    var panelShown: Boolean

    /**
     * What the file at [path] in the repository is. [within] is the directory of [project] there, `""` for the repository's
     * top, else ending in `/`; a file may be outside it. [document] is the one in front, and may not have the file any more.
     */
    fun itemOf(path: String, within: String, project: GitProject, document: GitDocument): GitItem

    /** What differs between two versions of the file at [path], null where a version has no such file; empty where nothing can be said of it. */
    suspend fun changes(path: String, before: String?, after: String?): List<GitValueChange>

    /** Selects what [item] is in [document], where it is to be seen there; false where it is not. */
    fun select(document: GitDocument, item: GitItem): Boolean

    /** The name the own file of a project saved into a repository gets. */
    val projectFile: String

    /** The paths of the projects' own files in [repository], the nearest its top first. */
    suspend fun projectsIn(repository: Repository): List<String>

    /** What the project whose own file is at [place] is called. */
    fun projectTitle(place: String): String

    /** Opens the project at [place]. */
    fun open(place: String)

    /** Whether the document in front can be saved somewhere. */
    val canSave: Boolean

    /** Saves [document] as a project, its own file at [place], and has it there from then on. */
    fun saveAt(document: GitDocument, place: String)

    /** [document]'s repository is let go of: it stays open, all of it unsaved and its place forgotten, among the recent files too. */
    fun letGo(document: GitDocument)

    /** [text] as a file can be named, itself where it can. */
    fun fileName(text: String): String
}

package com.isycat.ditto.github.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto.github.GitBackend
import com.isycat.ditto.github.GitHub
import com.isycat.ditto.github.GitHubPlace
import com.isycat.ditto.github.Repository
import com.isycat.ditto.github.read
import com.isycat.ditto.github.write
import kotlinx.coroutines.runBlocking
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import java.io.File

/** A plan of a shelf: its depth, in a file of its own beside the plan's own file. */
internal class Plan(title: String, depth: String, place: String? = null) : GitDocument {
    override var title by mutableStateOf(title)
    override var place by mutableStateOf(place)
    var depth by mutableStateOf(depth)
    var saved by mutableStateOf(depth.takeIf { place != null })
    override val dirty get() = depth != saved
    override val project get() = place?.takeIf { steps(it).endsWith("/$PLAN") }
}

internal const val PLAN = "project.plan"
internal const val SHELF = "shelf.txt"

/** A file beside the plan that the program can say nothing of. */
internal const val PHOTO = "photo.bin"

/** [place] with one kind of slash, as Windows' places have the other. */
private fun steps(place: String) = place.replace('\\', '/')

/** What a plan is as files, by their names beside each other. */
internal fun planFiles(depth: String) = mapOf(PLAN to "plan\n", SHELF to "depth: $depth\n")

private fun depthIn(text: String?) = text?.lineSequence()?.firstNotNullOfOrNull { it.substringAfter("depth: ", "").ifEmpty { null } }

/** A small program of plans, the least that the git panel needs around it. What can't be done in it fails the test. */
internal class Plans(private val gitHub: GitHub? = null, local: GitBackend? = null) : GitProgram {
    override val name = "Plans"
    override val documents = mutableStateListOf<Plan>()
    override val front get() = documents.lastOrNull()
    override var panelShown by mutableStateOf(true)
    override val projectFile = PLAN
    override val canSave = true
    val told = mutableListOf<String>()
    var selected: Any? = null

    /** Whether the shelf is to be seen in the view, where a press on its file selects it. */
    var inView = false
    val git = GitController(this, local, gitHub)

    @Composable
    fun Screen() {
        GitLayer(git)
        EditorTheme {
            Column(Modifier.size(340.dp, 900.dp)) { front?.let { if (panelShown) GitPanelContent(git, it) } }
        }
    }

    private suspend fun repository(at: GitHubPlace) = checkNotNull(checkNotNull(gitHub).repository(at.name))

    private suspend fun write(place: String, depth: String) {
        val at = GitHubPlace.of(place)
        if (at != null) return repository(at).write(planFiles(depth).mapKeys { at.directory + it.key })
        planFiles(depth).forEach { (name, text) -> File(place).resolveSibling(name).apply { parentFile.mkdirs() }.writeText(text) }
    }

    private suspend fun depthAt(place: String): String? {
        val at = GitHubPlace.of(place) ?: return depthIn(File(place).resolveSibling(SHELF).readText())
        return depthIn(repository(at).read(at.directory + SHELF))
    }

    override suspend fun save(document: GitDocument) {
        val plan = document as Plan
        write(checkNotNull(plan.place), plan.depth)
        plan.saved = plan.depth
        plan.project?.let(git::onProjectSaved)
    }

    override suspend fun reload(repoRoot: String): String? {
        documents.filter { it.place?.let(::steps)?.startsWith(steps(repoRoot), ignoreCase = true) == true }.forEach { plan ->
            plan.depth = checkNotNull(depthAt(checkNotNull(plan.place)))
            plan.saved = plan.depth
        }
        return null
    }

    override fun tell(text: String) {
        told += text
    }

    override fun itemOf(path: String, within: String, project: GitProject, document: GitDocument): GitItem {
        val name = path.removePrefix(within)
        return if (name == SHELF) GitItem("Shelf", "Part", Icons.Save, what = SHELF) else GitItem(name, "File", Icons.Save, told = name != PHOTO)
    }

    override suspend fun changes(path: String, before: String?, after: String?): List<GitValueChange> {
        val (old, new) = depthIn(before) to depthIn(after)
        return if (old == new) emptyList() else listOf(GitValueChange("Depth", old, new))
    }

    override fun select(document: GitDocument, item: GitItem): Boolean {
        if (!inView || item.what == null) return false
        selected = item.what
        return true
    }

    override suspend fun projectsIn(repository: Repository) =
        repository.copy.paths.filter { it.substringAfterLast('/') == PLAN }.sortedBy { path -> path.count { it == '/' } }

    override fun projectTitle(place: String) = steps(place).substringBeforeLast('/').substringAfterLast('/')

    override fun open(place: String) = runBlocking {
        documents += Plan(projectTitle(place), checkNotNull(depthAt(place)), place)
    }

    override fun saveAt(document: GitDocument, place: String) = runBlocking {
        (document as Plan).place = place
        save(document)
    }

    override fun letGo(document: GitDocument) {
        (document as Plan).run {
            place = null
            saved = null
        }
    }

    override fun fileName(text: String) = text.filter { it.isLetterOrDigit() || it in " -_." }
}

package com.isycat.ditto.github.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tone
import com.isycat.ditto.github.GitHub
import com.isycat.ditto.github.GitHubPlace
import com.isycat.ditto.github.Given
import com.isycat.ditto.github.Repository
import com.isycat.ditto.github.isOnGitHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import toolkit.text.SourceText
import toolkit.text.loc
import toolkit.ui.Icons

/** Test tag of the dialog that connects a repository on GitHub. */
const val GITHUB_DIALOG = "github-dialog"

/** One of the program's entries for GitHub, which it puts among its commands and menus. */
class GitHubAction internal constructor(
    val title: SourceText,
    val icon: ImageVector,
    private val offered: (GitController) -> Boolean,
    private val does: (GitController) -> Unit,
) {
    /** Whether it can be done now; an entry that can't be is not shown, as where the program has no address to sign in at. */
    fun available(git: GitController): Boolean = offered(git)

    fun run(git: GitController) = does(git)
}

/** Opening a project from a repository on GitHub, putting the document in front into one, and letting go of its repository. */
object GitHubActions {
    val Open = GitHubAction("Open from GitHub…", GitIcons.FromCloud, { it.gitHubOffered }) { it.connect(null) }
    val Connect = GitHubAction("Connect repository…", GitIcons.ToCloud, { it.canConnect() }) { it.connect(it.program.front) }
    val Disconnect = GitHubAction("Disconnect repository…", GitIcons.NoCloud, { it.repositoryInFront() != null }) {
        it.pendingDialog = GitDialogState.Disconnect(checkNotNull(it.repositoryInFront()), it.snapshot?.changes?.size ?: 0)
    }
}

/** Whether the document in front can go into a repository: where one is offered, and it is in none yet, here or on GitHub. */
private fun GitController.canConnect() =
    gitHubOffered && program.canSave && program.front?.place?.let(::isOnGitHub) != true && projectInFront() == null

/** The repository on GitHub the document in front is in; null where it is in none. */
private fun GitController.repositoryInFront(): String? = program.front?.place?.let(GitHubPlace::of)?.name

/** Asks for a repository on GitHub: to put [saving] in as a project, or where it is null to open a project from. */
internal fun GitController.connect(saving: GitDocument?) {
    connecting = GitHubConnecting(this, checkNotNull(gitHub), saving)
}

/**
 * Connecting a repository: GitHub asks the person which ones the program may reach, one of them is chosen here, and a
 * project in it opens, or [saving] is saved into it as one. Nothing but the working copy outlives the session.
 */
internal class GitHubConnecting(private val git: GitController, private val gitHub: GitHub, val saving: GitDocument?) {
    sealed interface Step {
        /** Says what GitHub will ask, before it does. */
        data object Start : Step

        /** GitHub's page is open, or it is being read. */
        data object Waiting : Step

        /** The person chooses repositories on GitHub's page, and says here when that is done. */
        data object Choosing : Step

        data class Repositories(val given: List<Given>) : Step {
            /** Each by its number, which is what is picked. */
            val byNumber = given.associateBy { it.id }
        }

        data class Projects(val repository: Repository, val roots: List<String>) : Step

        /** Where in [repository] the document goes, beside the projects at [roots]. */
        data class Directory(val repository: Repository, val roots: List<String>) : Step
    }

    /** The program, as the person knows it. */
    val app: String get() = git.program.name

    /** What the project in [repository] whose own file is at [root] is called. */
    fun titleOf(repository: Repository, root: String) = git.program.projectTitle(GitHubPlace(repository.copy.link.name, root).toString())

    var step: Step by mutableStateOf(Step.Start)
        private set
    var problem: String? by mutableStateOf(null)
    var picked: Long? by mutableStateOf(null)
    var pickedRoot: String? by mutableStateOf(null)
    var directory: String by mutableStateOf("")

    /** Why nothing can be saved in [directory] of what [on] holds; null where it can. */
    fun wrongDirectory(on: Step.Directory): String? {
        val under = directoryPath()
        val names = under.split('/').filter(String::isNotEmpty)
        return when {
            names.any { git.program.fileName(it) != it || it == "." || it == ".." } -> "Enter a valid directory name".loc
            on.roots.any { it.substring(0, it.lastIndexOf('/') + 1) == under } -> "A project is there already. Choose another directory.".loc
            else -> null
        }
    }

    private fun directoryPath() = directory.trim().trim('/').let { if (it.isEmpty()) "" else "$it/" }

    /** Lists the repositories the person gave access to; where they have just [chosen] on GitHub and it is one, goes on with it. */
    suspend fun list(chosen: Boolean = false) {
        val back = if (chosen) Step.Choosing else Step.Start
        var one = false
        val done = trying(back) {
            val given = gitHub.connection.repositories()
            val listed = Step.Repositories(given)
            one = given.size == 1
            picked = given.singleOrNull()?.id ?: picked?.takeIf { it in listed.byNumber }
            step = listed
        }
        if (done && chosen && one) connect()
    }

    /** Opens GitHub's page where the person chooses which repositories the program may reach. */
    suspend fun choose() {
        trying(step) {
            gitHub.connection.choose()
            step = Step.Choosing
        }
    }

    /** Connects the repository picked, and finds the projects in it. */
    suspend fun connect() {
        val from = step as? Step.Repositories ?: return
        val given = from.byNumber[picked] ?: return
        trying(from) {
            val repository = gitHub.connect(given)
            val roots = git.program.projectsIn(repository)
            when {
                saving != null -> {
                    directory = if (roots.any { '/' !in it }) git.program.fileName(saving.title) else ""
                    step = Step.Directory(repository, roots)
                }
                roots.size == 1 -> open(repository, roots.single())
                roots.isEmpty() -> {
                    step = from
                    problem = "{repository} has no {app} project yet. Open a document and use Connect repository to put it there.".loc("repository" to given.name, "app" to app)
                }
                else -> step = Step.Projects(repository, roots)
            }
        }
    }

    fun open(repository: Repository, root: String) {
        close()
        git.program.open(GitHubPlace(repository.copy.link.name, root).toString())
    }

    /** Saves the document into [on]'s repository as a project; it is on GitHub once it is committed. */
    fun save(on: Step.Directory) {
        close()
        val place = GitHubPlace(on.repository.copy.link.name, directoryPath() + git.program.projectFile).toString()
        git.program.saveAt(checkNotNull(saving), place)
        git.program.panelShown = true
    }

    fun close() {
        gitHub.connection.cancel()
        git.connecting = null
    }

    /** Does [work], waited for; what keeps it from being done is said on [back]. Whether it was done. */
    private suspend fun trying(back: Step, work: suspend () -> Unit): Boolean {
        problem = null
        step = Step.Waiting
        val why = whyNotOnGitHub(app, work) ?: return true
        problem = why
        step = back
        return false
    }
}

/** What the dialog asks at [this] step, its title. */
private fun GitHubConnecting.Step.question(app: String): String = when (this) {
    is GitHubConnecting.Step.Repositories -> if (given.isEmpty()) {
        "Which repository may {app} use?".loc("app" to app)
    } else {
        "Which repository?".loc
    }
    is GitHubConnecting.Step.Projects -> "Which project in {repository}?".loc("repository" to repository.copy.link.name)
    is GitHubConnecting.Step.Directory -> "Where in {repository}?".loc("repository" to repository.copy.link.name)
    else -> "Which repository may {app} use?".loc("app" to app)
}

/** The dialog that connects a repository, a step at a time. */
@Composable
internal fun GitHubDialog(connecting: GitHubConnecting) {
    val scope = rememberCoroutineScope()
    val problem: @Composable () -> Unit = {
        connecting.problem?.let { NoticeBar(it, Modifier.fillMaxWidth(), tone = Tone.Failed, inPanel = true) }
    }
    when (val step = connecting.step) {
        GitHubConnecting.Step.Start -> Connect(connecting, "Continue on GitHub".loc, { scope.launch { connecting.list() } }) {
            problem()
            Asked("GitHub first asks if {app} may act for you, then you tick the repositories. {app} can read and push to every repository you tick, and no other. It never gets admin access.".loc("app" to connecting.app))
        }
        GitHubConnecting.Step.Waiting -> Connect(connecting, "Continue on GitHub".loc, {}, enabled = false) { Waiting() }
        GitHubConnecting.Step.Choosing -> Connect(connecting, "I have chosen".loc, {
            scope.launch { connecting.list(chosen = true) }
        }) {
            problem()
            Asked("Choose the repository on GitHub's page, then come back here.".loc)
        }
        is GitHubConnecting.Step.Repositories -> Repositories(connecting, step, scope, problem)
        is GitHubConnecting.Step.Projects -> Connect(
            connecting,
            "Open".loc,
            { connecting.pickedRoot?.let { connecting.open(step.repository, it) } },
            enabled = connecting.pickedRoot != null,
        ) {
            ItemList(
                step.roots.map {
                    ListItem(it, connecting.titleOf(step.repository, it), about = it, icon = GitIcons.Project)
                },
                connecting.pickedRoot,
                { connecting.pickedRoot = it ?: connecting.pickedRoot },
                oneColumn = true,
            )
        }
        is GitHubConnecting.Step.Directory -> {
            val wrong = connecting.wrongDirectory(step)
            Connect(connecting, "Save".loc, { connecting.save(step) }, enabled = wrong == null) {
                Asked("The document is saved there as a project. It is on GitHub once you commit it in the Git panel.".loc)
                AskedName("Directory".loc, connecting.directory, {
                    connecting.directory = it
                }, "Top of the repository".loc, wrong)
            }
        }
    }
}

@Composable
private fun Repositories(
    connecting: GitHubConnecting,
    step: GitHubConnecting.Step.Repositories,
    scope: CoroutineScope,
    problem: @Composable () -> Unit,
) {
    val choose: () -> Unit = { scope.launch { connecting.choose() } }
    if (step.given.isEmpty()) {
        Connect(connecting, "Choose on GitHub".loc, choose) {
            problem()
            Asked("On GitHub, pick \"Only select repositories\" and choose the one your project is in or goes into.".loc, "{app} has no repository yet".loc("app" to connecting.app))
        }
        return
    }
    Connect(
        connecting,
        "Connect".loc,
        { scope.launch { connecting.connect() } },
        enabled = connecting.picked != null,
        aside = { Button("Add another…".loc, choose, kind = ButtonKind.Text) },
    ) {
        problem()
        ItemList(
            step.given.map { ListItem(it.id, it.name, icon = if (it.private) Icons.Lock else Icons.World) },
            connecting.picked,
            { connecting.picked = it ?: connecting.picked },
            oneColumn = true,
        )
    }
}

@Composable
private fun Connect(
    connecting: GitHubConnecting,
    main: String,
    onMain: () -> Unit,
    enabled: Boolean = true,
    aside: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) = AnswerDialog(
    connecting.step.question(connecting.app),
    connecting::close,
    main,
    onMain,
    Modifier.testTag(GITHUB_DIALOG),
    width = DialogWidth.Form,
    enabled = enabled,
    aside = aside,
) { content() }

@Composable
private fun Waiting() = Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    LoadingMark(size = 20.dp)
    Text("Waiting for GitHub…".loc, style = Ditto.type.body)
}

/** Asks GitHub again for access to the project's repository, where signing in has ended, then goes on with what needed it. */
@Composable
internal fun GitHubSignInDialog(git: GitController, dialog: GitDialogState.SignIn, close: () -> Unit, modifier: Modifier) {
    val gitHub = checkNotNull(git.gitHub)
    val scope = rememberCoroutineScope()
    var waiting by remember(dialog) { mutableStateOf(false) }
    var problem by remember(dialog) { mutableStateOf<String?>(null) }
    val name = checkNotNull(GitHubPlace.of(dialog.repoRoot)).name
    AnswerDialog(
        "Ask GitHub for access to {repository}?".loc("repository" to name),
        {
            gitHub.connection.cancel()
            close()
        },
        "Continue on GitHub".loc,
        {
            waiting = true
            problem = null
            scope.launch {
                problem = whyNotOnGitHub(git.program.name) { gitHub.connection.signIn(checkNotNull(gitHub.repository(name)).copy.link.number) }
                if (problem == null) {
                    close()
                    dialog.again()
                } else {
                    waiting = false
                }
            }
        },
        modifier,
        width = DialogWidth.Form,
        enabled = !waiting,
    ) {
        problem?.let { NoticeBar(it, Modifier.fillMaxWidth(), tone = Tone.Failed, inPanel = true) }
        if (waiting) Waiting() else Asked("{app} is not signed in to GitHub any more. Your work is saved here meanwhile.".loc("app" to git.program.name))
    }
}

/** Asks before the repository is let go of here: its documents stay open, saved nowhere. */
@Composable
internal fun GitHubDisconnectDialog(git: GitController, dialog: GitDialogState.Disconnect, close: () -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val gitHub = checkNotNull(git.gitHub)
    AnswerDialog(
        "Disconnect {repository}?".loc("repository" to dialog.repository),
        close,
        "Disconnect".loc,
        {
            close()
            // Closing the dialog ends what it started, so this is the panel's own work.
            git.enqueue { git.disconnect(dialog.repository) }
        },
        modifier,
        kind = if (dialog.uncommitted > 0) ButtonKind.Danger else ButtonKind.Main,
        width = DialogWidth.Form,
        aside = { Button("Permissions on GitHub".loc, { scope.launch { gitHub.connection.choose() } }, kind = ButtonKind.Text) },
    ) {
        if (dialog.uncommitted > 0) {
            NoticeBar(
                "Changes not committed: {count}. They will not be on GitHub.".loc("count" to dialog.uncommitted),
                Modifier.fillMaxWidth(),
                tone = Tone.Warning,
                inPanel = true,
            )
        }
        Asked("The files on GitHub stay. {app} forgets its copy here and its access. What is open stays open, unsaved until you save it somewhere.".loc("app" to git.program.name))
    }
}

/** Lets go of the repository [name]: what is open from it stays open, saved nowhere, so nothing in it is lost. */
private suspend fun GitController.disconnect(name: String) {
    program.documents.filter { it.place?.let(GitHubPlace::of)?.name.equals(name, ignoreCase = true) }.forEach(program::letGo)
    if (!checkNotNull(gitHub).disconnect(name)) {
        program.tell("{repository} is disconnected here. GitHub could not be reached, so it was not told.".loc("repository" to name))
    }
}

package com.isycat.ditto.github.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.isycat.ditto.github.Answer
import com.isycat.ditto.github.ChangeKind
import com.isycat.ditto.github.ConflictResolution
import com.isycat.ditto.github.Connection
import com.isycat.ditto.github.FolderCopy
import com.isycat.ditto.github.GitBranch
import com.isycat.ditto.github.GitHub
import com.isycat.ditto.github.GitHubPages
import com.isycat.ditto.github.GitOp
import com.isycat.ditto.github.GitRef
import com.isycat.ditto.github.Http
import com.isycat.ditto.github.Returned
import com.isycat.ditto.github.SignIn
import com.isycat.ditto.github.SignedInMeanwhile
import com.isycat.ditto.github.StandInGitHub
import com.isycat.ditto.github.Unreachable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A project in a repository on GitHub, stood in for: connected, opened, saved and committed in the panel, without git. */
@OptIn(ExperimentalTestApi::class)
class GitHubUiTest {
    private val kept: Path = Files.createTempDirectory("github-ui")
    private val gitHub = StandInGitHub()
    private val visited = mutableListOf<String>()

    @AfterTest
    fun removeFiles() {
        kept.toFile().deleteRecursively()
    }

    /** The repositories the person has given access to on GitHub. */
    private var given = """[{"id":1,"full_name":"somebody/part","default_branch":"main","private":true}]"""

    /** Whether GitHub still takes who signed in before. */
    private var stays = true

    private val http = Http { method, url, headers, body ->
        when (url) {
            "https://sign.example/app/app" -> Answer(200, """{"client":"c","slug":"s","callback":"https://sign.example/app/callback","connected":""}""")
            "https://sign.example/app/repositories" -> {
                stays = true
                Answer(200, """{"repositories":$given,"pass":"sealed"}""")
            }
            "https://sign.example/app/token" -> if ("\"code\":{" in body.orEmpty() || (stays && "sealed" in body.orEmpty())) {
                gitHub.signedIn = true
                Answer(200, """{"token":"only-1","seconds":28800,"pass":"sealed"}""")
            } else {
                Answer(403, """{"reason":"SIGN_IN"}""")
            }
            "https://sign.example/app/leave" -> if (gitHub.away) throw Unreachable() else Answer(200, "{}")
            else -> gitHub.send(method, url, headers, body)
        }
    }

    /** A person who says yes on GitHub's page at once. */
    private inner class SaysYes : GitHubPages {
        override suspend fun visit(signIn: SignIn, at: (String, String?) -> String): Returned {
            val address = at(signIn.callback, null).also(visited::add)
            return Returned(signIn.callback, mapOf("code" to "good", "state" to address.substringAfter("state=").substringBefore('&')))
        }

        override fun open(address: String) {
            visited += address
        }

        override fun done() = Unit
    }

    private val signedIn = SignedInMeanwhile()

    /** The program started anew: what it kept is there, and the system knows who is signed in. */
    private fun started() = Plans(
        GitHub(http, Connection(http, "https://sign.example/app/", SaysYes(), signedIn)) {
            FolderCopy(FilePath.of(kept.toString()), it, Dispatchers.Unconfined)
        },
    )

    private fun ComposeUiTest.shows(program: Plans) {
        setContent { program.Screen() }
        waitForIdle()
        assertTrue(program.git.gitHubOffered)
    }

    /** Waits out the moment in which another window could have renewed the access, before GitHub is asked again. */
    private fun ComposeUiTest.waitForAccess() {
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
    }

    private fun ComposeUiTest.press(text: String, within: String) {
        onNode(hasText(text) and hasAnyAncestor(hasTestTag(within))).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.connect(program: Plans, entry: GitHubAction): Plan {
        assertTrue(entry.available(program.git))
        entry.run(program.git)
        waitForIdle()
        press("Continue on GitHub", GITHUB_DIALOG)
        press("Connect", GITHUB_DIALOG)
        return checkNotNull(program.front)
    }

    private fun ComposeUiTest.does(program: Plans, op: GitOp) {
        program.git.performOp(op, reloadAfter = true)
        waitForIdle()
    }

    private fun ComposeUiTest.commit(program: Plans, plan: Plan, message: String) {
        program.git.saveNow(plan)
        waitForIdle()
        program.git.stageAllChanges(stage = true)
        waitForIdle()
        program.git.commitStaged(message)
        waitForIdle()
    }

    private fun depth(branch: String = "main") = gitHub.files(branch).getValue(SHELF).removePrefix("depth: ").trim()

    @Test
    fun aProjectOpensIsSavedAndIsCommittedAndTheNextStartStaysSignedIn() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        val plan = connect(program, GitHubActions.Open)
        assertEquals("github://somebody/part/$PLAN", plan.place, "the one project in the repository opens")
        onNodeWithTag(GIT_PANEL_CONTENT).assertExists()

        plan.depth = "16 mm"
        waitForIdle()
        press("Save", GIT_UNSAVED_BANNER)
        assertFalse(plan.dirty)
        assertEquals("10 mm", depth(), "a save is no commit")
        commit(program, plan, "Thicker")
        assertNull(program.git.problem)
        assertEquals("16 mm" to "Thicker", depth() to gitHub.message())

        // The next start reads what was kept, GitHub away, and needs it only for the next commit.
        gitHub.away = true
        val asked = visited.size
        val again = started()
        again.open(checkNotNull(plan.place))
        val reopened = checkNotNull(again.front)
        reopened.depth = "18 mm"
        runBlocking { again.save(reopened) }
        assertEquals(asked, visited.size)
        gitHub.away = false
        runBlocking {
            again.git.syncNow()
            val changed = checkNotNull(again.git.snapshot).changes.map { it.path }
            assertEquals(listOf(SHELF), changed)
            checkNotNull(again.git.backend).run {
                run("github://somebody/part", GitOp.Stage(changed))
                run("github://somebody/part", GitOp.Commit("Thicker still"))
            }
        }
        assertEquals("18 mm", depth())
        assertEquals(asked, visited.size, "who is signed in stays so")
        val files = kept.toFile().walkTopDown().filter { it.isFile }.map { it.readText() }.toList()
        assertTrue(files.isNotEmpty() && files.none { "only-1" in it || "sealed" in it }, "no access is in a file")
    }

    @Test
    fun aCommitWhereSigningInHasEndedAsksGitHubFirstAndThenGoesOn() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        val plan = connect(program, GitHubActions.Open)
        stays = false
        gitHub.signedIn = false
        plan.depth = "16 mm"
        commit(program, plan, "Thicker")
        waitForAccess()
        assertIs<GitDialogState.SignIn>(program.git.pendingDialog)
        press("Continue on GitHub", GIT_DIALOG)
        assertNull(program.git.pendingDialog)
        assertEquals("16 mm", depth())
        assertEquals("", program.git.commitDraft)
    }

    @Test
    fun theOneRepositoryJustChosenOnGitHubIsNotAskedForAgain() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val one = given
        given = "[]"
        val program = started()
        shows(program)
        GitHubActions.Open.run(program.git)
        waitForIdle()
        press("Continue on GitHub", GITHUB_DIALOG)
        press("Choose on GitHub", GITHUB_DIALOG)
        given = one
        press("I have chosen", GITHUB_DIALOG)
        assertEquals("github://somebody/part/$PLAN", program.front?.place)
    }

    @Test
    fun aNewDocumentGoesIntoTheRepositoryBesideTheProjectThere() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm") + ("README.md" to "mine"))
        val program = started()
        program.documents += Plan("Bracket", "12 mm")
        shows(program)
        val plan = connect(program, GitHubActions.Connect)
        assertEquals("Bracket", checkNotNull(program.git.connecting).directory)
        press("Save", GITHUB_DIALOG)
        assertEquals("github://somebody/part/Bracket/$PLAN", plan.place)
        assertTrue(checkNotNull(program.git.snapshot).changes.all { it.kind == ChangeKind.UNTRACKED && it.path.startsWith("Bracket/") })
        commit(program, plan, "A bracket")
        assertContains(gitHub.files().keys, "Bracket/$PLAN")
        assertEquals("mine", gitHub.files()["README.md"])
        assertFalse(GitHubActions.Connect.available(program.git), "it is in a repository now")
    }

    @Test
    fun whereBothSidesChangedOneIsChosen() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        val plan = connect(program, GitHubActions.Open)
        gitHub.commit(planFiles("30 mm"))
        plan.depth = "16 mm"
        commit(program, plan, "Thicker")
        assertEquals("GitHub has newer commits. Pull them, then commit again.", program.git.problem)
        does(program, GitOp.Pull)
        val change = checkNotNull(program.git.snapshot).changes.single { it.kind == ChangeKind.CONFLICTED }
        does(program, GitOp.ResolveConflict(change.path, ConflictResolution.THEIRS))
        assertEquals("30 mm", plan.depth)
        assertTrue(checkNotNull(program.git.snapshot).changes.isEmpty())
    }

    @Test
    fun whatIsOpenAndUnsavedIsSavedBeforeGitHubsChangesComeIn() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        val plan = connect(program, GitHubActions.Open)
        gitHub.commit(planFiles("30 mm"))
        plan.depth = "16 mm"
        does(program, GitOp.Pull)
        assertEquals(ChangeKind.CONFLICTED, checkNotNull(program.git.snapshot).changes.single().kind)
        assertEquals("16 mm", plan.depth, "this side stands until one is chosen")
    }

    @Test
    fun aBranchIsMadeGoneToAndMergedWithASideChosen() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        val plan = connect(program, GitHubActions.Open)
        val git = program.git
        git.selectedTab = GitTab.BRANCHES
        does(program, GitOp.CreateBranch("deep"))
        plan.depth = "16 mm"
        commit(program, plan, "Thicker")
        assertEquals("16 mm" to "10 mm", depth("deep") to depth())

        press("main", GIT_BRANCH_LIST)
        assertEquals("main" to "10 mm", git.snapshot?.branch to plan.depth)
        plan.depth = "30 mm"
        commit(program, plan, "Thickest")
        does(program, GitOp.MergeBranch("deep"))
        val merging = checkNotNull(git.snapshot)
        val change = merging.changes.single()
        assertTrue(merging.merging && change.kind == ChangeKind.CONFLICTED)
        git.selectedTab = GitTab.CHANGES
        git.toggleChangeDiff(change)
        waitForIdle()
        val sides = git.diffsByKey.getValue(GitController.worktreeDiffKey(change.path)).single()
        assertEquals("16 mm" to "30 mm", sides.before to sides.after)
        onNodeWithText("Keep ours").performClick()
        waitForIdle()
        git.commitStaged("Merge deep")
        waitForIdle()
        assertNull(git.problem)
        assertEquals("30 mm", depth())
        assertEquals(2, gitHub.parents().size)
        assertFalse(checkNotNull(git.snapshot).merging)

        does(program, GitOp.RevertCommit(checkNotNull(git.snapshot).commits.first { it.subject == "Thicker" }.hash))
        assertTrue(checkNotNull(git.snapshot).reverting)
        onNodeWithTag(GIT_COMMIT_BUTTON).assertExists()
        onNodeWithText("Abort revert").performClick()
        waitForIdle()
        assertTrue(checkNotNull(git.snapshot).run { !reverting && changes.isEmpty() })
        assertEquals("main", git.snapshot?.mainBranch)
        does(program, GitOp.DeleteBranch("deep"))
        assertEquals(listOf("main"), checkNotNull(git.snapshot).branches.map(GitBranch::name))
    }

    @Test
    fun theHistoryIsReadFromGitHubAndNeedsAccess() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        gitHub.commit(planFiles("12 mm"))
        val program = started()
        shows(program)
        connect(program, GitHubActions.Open)
        val git = program.git
        git.selectedTab = GitTab.HISTORY
        waitForIdle()
        val snapshot = checkNotNull(git.snapshot)
        assertEquals(2, snapshot.commits.size)
        assertEquals(listOf("main"), snapshot.commits.first().refs.map(GitRef::name))
        assertFalse(snapshot.hasMoreCommits)
        val newest = snapshot.commits.first()
        onNodeWithTag("$GIT_COMMIT_ROW:${newest.shortHash}").performClick()
        waitForIdle()
        git.toggleCommitFileDiff(newest, git.commitFilesBySha.getValue(newest.hash).single())
        waitForIdle()
        val change = git.diffsByKey.values.single().single()
        assertEquals("10 mm" to "12 mm", change.before to change.after)

        // Without access the kept files open as ever, and the history says what it needs.
        stays = false
        gitHub.signedIn = false
        val again = started()
        again.open("github://somebody/part/$PLAN")
        runBlocking { again.git.syncNow() }
        assertFalse(checkNotNull(again.git.snapshot).run { historyRead || branchesRead })
    }

    @Test
    fun theHistoryIsThereOnceGitHubWasAsked() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        runBlocking { checkNotNull(started().git.gitHub).run { connect(connection.repositories().single()).content(SHELF) } }
        stays = false
        gitHub.signedIn = false
        val program = started()
        program.open("github://somebody/part/$PLAN")
        shows(program)
        program.git.selectedTab = GitTab.HISTORY
        waitForIdle()
        waitForAccess()
        press("Continue on GitHub", GIT_PANEL_CONTENT)
        press("Continue on GitHub", GIT_DIALOG)
        onNodeWithTag(GIT_DIALOG).assertDoesNotExist()
        assertTrue(checkNotNull(program.git.snapshot).historyRead)
    }

    @Test
    fun disconnectingKeepsWhatIsOpenAndForgetsTheRest() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        val plan = connect(program, GitHubActions.Open)
        assertTrue(kept.toFile().walkTopDown().any { it.isFile })
        GitHubActions.Disconnect.run(program.git)
        waitForIdle()
        press("Disconnect", GIT_DIALOG)
        assertNull(plan.place)
        assertTrue(plan.dirty)
        assertEquals("10 mm", plan.depth)
        assertTrue(kept.toFile().walkTopDown().none { it.isFile }, "nothing of the repository is kept")
        assertTrue(GitHubActions.Connect.available(program.git))
        assertFalse(GitHubActions.Disconnect.available(program.git))
    }

    @Test
    fun savesTypeMenuPutsTheDocumentIntoARepositoryWithoutASave() = runComposeUiTest {
        gitHub.commit(mapOf("README.md" to "mine"))
        val program = started()
        program.documents += Plan("Bracket", "10 mm")
        shows(program)
        val page = SavedInPage(program.git)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val first = scope.async { page.asFile(checkNotNull(program.front), ask = false, "Plan (.plan)") }
        waitForIdle()
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertTrue(runBlocking { first.await() })
        assertTrue(runBlocking { page.asFile(checkNotNull(program.front), ask = false, "Plan (.plan)") }, "it is not asked again")

        val second = scope.async { page.asFile(checkNotNull(program.front), ask = true, "Plan (.plan)") }
        waitForIdle()
        onNodeWithTag(SAVE_TYPE).performClick()
        waitForIdle()
        onNodeWithText("Project on GitHub…").performClick()
        waitForIdle()
        assertFalse(runBlocking { second.await() })
        assertNull(program.git.saveQuestion)
        assertEquals(program.front, program.git.connecting?.saving)
    }

    @Test
    fun theCommitMessageKeepsTheKeyboard() = runComposeUiTest {
        gitHub.commit(planFiles("10 mm"))
        val program = started()
        shows(program)
        connect(program, GitHubActions.Open)
        onNodeWithTag(GIT_COMMIT_FIELD).performClick()
        waitForIdle()
        val field = onNode(hasSetTextAction() and (hasTestTag(GIT_COMMIT_FIELD) or hasAnyAncestor(hasTestTag(GIT_COMMIT_FIELD))))
        field.assertIsFocused().performTextInput("Thicker")
        waitForIdle()
        field.assertIsFocused()
        assertEquals("Thicker", program.git.commitDraft)
    }
}

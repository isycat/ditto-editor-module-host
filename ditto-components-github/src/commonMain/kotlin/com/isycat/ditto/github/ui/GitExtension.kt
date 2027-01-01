package com.isycat.ditto.github.ui

import com.isycat.ditto.github.GitOp
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.ExtensionCommand
import toolkit.appshell.keys.ShownKeyScope
import toolkit.text.SourceText

/**
 * Git among the program's commands, and the scope its keys act in while the project in front is in a repository. [id] names it
 * among the program's extensions and is its key scope's name as well, which the person's own keys are kept by.
 */
class GitExtension(private val git: GitController, override val id: String) : EditorExtension {
    override val name: SourceText = "Git"
    override val apiVersion = EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) {
        host.keyScope(ShownKeyScope(id, "In Git panel", "when a Git project is open", GitPanelIcon)) { git.projectInFront() != null }

        host.gitCommand("Git: Commit", "Open Git changes to commit staged edits") {
            git.selectedTab = GitTab.CHANGES
            git.program.panelShown = true
        }
        host.gitCommand("Git: Switch branch", "Open Git branches to switch branches") {
            git.selectedTab = GitTab.BRANCHES
            git.program.panelShown = true
        }
        host.gitCommand("Git: New branch", "Create a new Git branch from HEAD") {
            git.selectedTab = GitTab.BRANCHES
            git.program.panelShown = true
            git.pendingDialog = GitDialogState.NewBranch(startPoint = null)
        }
        host.gitCommand("Git: Fetch", "Fetch updates from the remote") {
            git.performOp(GitOp.Fetch)
        }
        host.gitCommand("Git: Pull", "Pull updates from the remote") {
            git.performOp(GitOp.Pull, reloadAfter = true)
        }
        host.gitCommand("Git: Push", "Push commits to the remote") {
            git.performOp(GitOp.Push)
        }
        host.gitCommand("Git: Refresh", "Refresh Git status, branches and log") {
            git.requestRefresh()
        }
        host.gitCommand("Git: Toggle panel", "Fold or unfold the Git panel") {
            git.program.run { panelShown = !panelShown }
        }
    }

    private fun EditorExtensionHost.gitCommand(title: SourceText, description: SourceText, run: () -> Unit) {
        command(ExtensionCommand(title, description) { if (git.projectInFront() != null) run() })
    }
}

package com.isycat.ditto.github.ui

import com.isycat.ditto.github.GitHubFailure
import com.isycat.ditto.github.NotConnected
import toolkit.text.loc

/** Does [work], and says what kept it from being done on GitHub; null where nothing did. */
internal suspend fun whyNotOnGitHub(app: String, work: suspend () -> Unit): String? = try {
    work()
    null
} catch (failed: GitHubFailure) {
    whyOnGitHub(failed, app)
} catch (none: NotConnected) {
    whyNotConnected(none, app)
}

/** Why nobody is connected, as the person is told it in the program [app]. */
fun whyNotConnected(none: NotConnected, app: String): String = when (none) {
    is NotConnected.Declined -> "GitHub gave no access: it was declined on its page.".loc
    is NotConnected.Stale -> "GitHub's answer came too late. Try again.".loc
    is NotConnected.NoAccess -> "{app} has no access to this repository. Add it on GitHub, or pick another.".loc("app" to app)
    is NotConnected.SignedOut -> "Access to GitHub is needed first. Use Open from GitHub to connect the repository again.".loc
    is NotConnected.Blocked -> "The browser blocked GitHub's window. Allow pop-ups for this page and try again.".loc
    is NotConnected.Unavailable -> "Signing in to GitHub does not work right now. Try again later.".loc
}

/** What kept something from being done on GitHub, as the person is told it in the program [app]. */
fun whyOnGitHub(failure: GitHubFailure, app: String): String = when (failure) {
    is GitHubFailure.Offline -> "GitHub can't be reached. Your work is saved here; try again when you are online.".loc
    is GitHubFailure.SignedOut -> "Access to GitHub is needed first. Use Open from GitHub to connect the repository again.".loc
    is GitHubFailure.NotAllowed -> "{app} has no access to this repository. Add it on GitHub, or pick another.".loc("app" to app)
    is GitHubFailure.TooMany -> "GitHub asks to wait a while before going on.".loc
    is GitHubFailure.Moved -> "GitHub has newer commits. Pull them, then commit again.".loc
    is GitHubFailure.NotCommitted -> "Commit or discard your changes first".loc
    is GitHubFailure.NotMerged -> "This branch has commits that are not merged, so it stays.".loc
    is GitHubFailure.Workflows -> "This changes files in .github/workflows. GitHub needs a permission for that which {app} never asks for. Do it on GitHub or with git.".loc("app" to app)
    is GitHubFailure.NameTaken -> "GitHub does not take that name. There may be one like it already.".loc
    is GitHubFailure.SideToChoose -> "Choose a side for each conflict first".loc
    is GitHubFailure.NothingStaged -> "Stage at least one change before committing".loc
    is GitHubFailure.Unexpected -> "GitHub answered with error {status}. Try again later.".loc("status" to failure.status)
}

package com.isycat.ditto.github

import kotlin.test.Test
import kotlin.test.assertEquals

/** What a person types as a remote, read. */
class ProjectGitTest {
    @Test
    fun parsesGitUrlsAndNormalHttpsWebLinks() {
        assertEquals(RemoteInput.None, ProjectGit.parseRemote(""))
        assertEquals(RemoteInput.None, ProjectGit.parseRemote("   "))
        assertEquals(
            RemoteInput.Valid("https://github.com/octo/plans.git"),
            ProjectGit.parseRemote("https://github.com/octo/plans"),
        )
        assertEquals(
            RemoteInput.Valid("https://github.com/octo/plans.git"),
            ProjectGit.parseRemote("https://github.com/octo/plans/"),
        )
        assertEquals(
            RemoteInput.Valid("https://github.com/octo/plans.git"),
            ProjectGit.parseRemote("https://github.com/octo/plans.git"),
        )
        assertEquals(
            RemoteInput.Valid("http://localhost:3000/org/part.git"),
            ProjectGit.parseRemote("http://localhost:3000/org/part"),
        )
        assertEquals(
            RemoteInput.Valid("git@github.com:octo/plans.git"),
            ProjectGit.parseRemote("git@github.com:octo/plans.git"),
        )
        assertEquals(
            RemoteInput.Valid("git@github.com:octo/plans.git"),
            ProjectGit.parseRemote("git@github.com:octo/plans"),
        )
        assertEquals(
            RemoteInput.Valid("ssh://git@github.com/octo/plans.git"),
            ProjectGit.parseRemote("ssh://git@github.com/octo/plans"),
        )
    }

    @Test
    fun rejectsMalformedRemoteUrls() {
        listOf(
            "not a url",
            "https://github.com",
            "https://github.com/",
            "https://github.com/org/my repo",
            "ftp://example.com/org/repo.git",
            "git@:org/repo.git",
        ).forEach { bad ->
            assertEquals(RemoteInput.Invalid, ProjectGit.parseRemote(bad), "expected invalid: $bad")
        }
    }
}

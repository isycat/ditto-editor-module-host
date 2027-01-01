package com.isycat.ditto.github

/** How git is set up for a newly saved project: initialized in the project directory, with an optional `origin` [remoteUrl]. */
data class ProjectGitSetup(val remoteUrl: String? = null)

/** Result of parsing a user-entered git remote URL. */
sealed interface RemoteInput {
    /** Blank input: initialize a local git repository without adding a remote. */
    data object None : RemoteInput

    /** Valid remote URL, normalized to [url] for `git remote add origin`. */
    data class Valid(val url: String) : RemoteInput

    /** Input cannot be parsed as a git URL or https web link. */
    data object Invalid : RemoteInput
}

/**
 * Parses and normalizes git remote URLs a person enters: supports `.git` URLs (HTTPS, HTTP, SSH, SCP-style
 * `git@host:owner/repo.git`, `git://`) as well as normal HTTPS/HTTP web links (`https://github.com/owner/repo`).
 */
object ProjectGit {
    /** Validates and normalizes [input] into [RemoteInput]. */
    fun parseRemote(input: String): RemoteInput {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return RemoteInput.None
        if (trimmed.any(Char::isWhitespace)) return RemoteInput.Invalid
        val normalized = normalizeHttp(trimmed) ?: normalizeScp(trimmed) ?: normalizeScheme(trimmed)
        return normalized?.let(RemoteInput::Valid) ?: RemoteInput.Invalid
    }

    /** Normalized remote URL for [input], or null when [input] is blank or invalid. */
    fun remoteUrlOf(input: String): String? = (parseRemote(input) as? RemoteInput.Valid)?.url

    private fun normalizeHttp(raw: String): String? {
        val scheme = HTTP_SCHEMES.firstOrNull { raw.startsWith(it, ignoreCase = true) } ?: return null
        val rest = raw.substring(scheme.length).substringBefore('#').substringBefore('?').trimEnd('/')
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val authority = rest.substring(0, slash)
        val path = rest.substring(slash + 1).trimEnd('/')
        if (!validHost(authority.substringAfter('@')) || path.isEmpty()) return null
        val clean = "${scheme.lowercase()}$authority/$path"
        return withGitSuffix(clean)
    }

    private fun normalizeScp(raw: String): String? {
        if ("://" in raw) return null
        val match = SCP_URL.matchEntire(raw) ?: return null
        val user = match.groupValues[1]
        val host = match.groupValues[2]
        val path = match.groupValues[3].trimEnd('/')
        if (!validHost(host) || path.isEmpty()) return null
        return withGitSuffix("$user@$host:$path")
    }

    private fun normalizeScheme(raw: String): String? {
        val scheme = GIT_SCHEMES.firstOrNull { raw.startsWith(it, ignoreCase = true) } ?: return null
        val rest = raw.substring(scheme.length).trimEnd('/')
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val authority = rest.substring(0, slash)
        val path = rest.substring(slash + 1).trimEnd('/')
        if (!validHost(authority.substringAfter('@')) || path.isEmpty()) return null
        return withGitSuffix("${scheme.lowercase()}$authority/$path")
    }

    private fun validHost(hostPort: String): Boolean {
        val host = hostPort.substringBefore(':')
        val dottedOrLocal = '.' in host || host.equals("localhost", ignoreCase = true)
        return host.isNotEmpty() && dottedOrLocal && !host.startsWith('.') && !host.endsWith('.')
    }

    private fun withGitSuffix(url: String): String = if (url.endsWith(GIT_SUFFIX, ignoreCase = true)) url else "$url$GIT_SUFFIX"

    private const val GIT_SUFFIX = ".git"
    private val HTTP_SCHEMES = listOf("https://", "http://")
    private val GIT_SCHEMES = listOf("ssh://", "git://")
    private val SCP_URL = Regex("^([A-Za-z0-9._-]+)@([^:/\\s]+):(.+)$")
}

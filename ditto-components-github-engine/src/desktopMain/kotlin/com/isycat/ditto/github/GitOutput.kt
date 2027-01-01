package com.isycat.ditto.github

private const val RECORD_SEP = '\u001e'
private const val FIELD_SEP = '\u0000'
private const val STATUS_ORDINARY_FIELDS = 9
private const val STATUS_RENAME_FIELDS = 10
private const val STATUS_UNMERGED_FIELDS = 11
private const val SHORT_HASH_LEN = 7
private const val BRANCH_FIELDS = 7
private const val BRANCH_UPSTREAM_INDEX = 3
private const val BRANCH_TRACK_INDEX = 4
private const val BRANCH_TIP_INDEX = 5
private const val BRANCH_SYMREF_INDEX = 6
private const val COMMIT_FIELDS = 6
private const val COMMIT_AUTHOR_INDEX = 3
private const val COMMIT_DATE_INDEX = 4
private const val COMMIT_SUBJECT_INDEX = 5
private const val COMMIT_REFS_INDEX = 6
private const val RENAME_TOKENS = 3
private val TRACK_AHEAD = Regex("""ahead (\d+)""")
private val TRACK_BEHIND = Regex("""behind (\d+)""")

internal data class ParsedStatus(
    val branch: String?,
    val detachedHash: String?,
    val upstream: String?,
    val ahead: Int,
    val behind: Int,
    val changes: List<GitChange>,
)

private class StatusRead {
    var oid: String? = null
    var branch: String? = null
    var detached: Boolean = false
    var upstream: String? = null
    var ahead: Int = 0
    var behind: Int = 0
    val changes = mutableListOf<GitChange>()

    fun header(entry: String) {
        when {
            entry.startsWith("# branch.oid ") -> oid = entry.removePrefix("# branch.oid ").trim()
            entry.startsWith("# branch.head ") -> {
                val head = entry.removePrefix("# branch.head ").trim()
                detached = head == "(detached)"
                branch = if (detached) null else head
            }
            entry.startsWith("# branch.upstream ") -> upstream = entry.removePrefix("# branch.upstream ").trim()
            entry.startsWith("# branch.ab ") -> {
                val parts = entry.removePrefix("# branch.ab ").trim().split(' ')
                ahead = parts.getOrNull(0)?.removePrefix("+")?.toIntOrNull() ?: 0
                behind = parts.getOrNull(1)?.removePrefix("-")?.toIntOrNull() ?: 0
            }
        }
    }

    fun entry(entry: String, nextToken: String?): Int = when {
        entry.startsWith("1 ") -> {
            val parts = entry.split(' ', limit = STATUS_ORDINARY_FIELDS)
            if (parts.size == STATUS_ORDINARY_FIELDS) addXYChanges(parts[1], parts[STATUS_ORDINARY_FIELDS - 1], null, changes)
            1
        }
        entry.startsWith("2 ") -> {
            val parts = entry.split(' ', limit = STATUS_RENAME_FIELDS)
            if (parts.size == STATUS_RENAME_FIELDS) addXYChanges(parts[1], parts[STATUS_RENAME_FIELDS - 1], nextToken, changes)
            2
        }
        entry.startsWith("u ") -> {
            val parts = entry.split(' ', limit = STATUS_UNMERGED_FIELDS)
            if (parts.size == STATUS_UNMERGED_FIELDS) {
                changes += GitChange(parts[STATUS_UNMERGED_FIELDS - 1], ChangeKind.CONFLICTED, staged = false)
            }
            1
        }
        entry.startsWith("? ") -> {
            changes += GitChange(entry.substring(2), ChangeKind.UNTRACKED, staged = false)
            1
        }
        else -> 1
    }

    fun build(): ParsedStatus =
        ParsedStatus(branch, if (detached) oid?.take(SHORT_HASH_LEN) else null, upstream, ahead, behind, changes)
}

private fun addXYChanges(xy: String, path: String, oldPath: String?, out: MutableList<GitChange>) {
    if (xy.length < 2) return
    statusCharToKind(xy[0])?.let { kind ->
        out += GitChange(path, kind, staged = true, oldPath = oldPath)
    }
    statusCharToKind(xy[1])?.let { kind ->
        out += GitChange(path, kind, staged = false, oldPath = oldPath)
    }
}

private fun statusCharToKind(code: Char): ChangeKind? = when (code) {
    'M', 'T' -> ChangeKind.MODIFIED
    'A' -> ChangeKind.ADDED
    'D' -> ChangeKind.DELETED
    'R', 'C' -> ChangeKind.RENAMED
    'U' -> ChangeKind.CONFLICTED
    else -> null
}

/** What `git` prints, read: every listing is asked for with its fields apart at NUL, so no name can break one. */
internal object GitOutput {
    /** Parses `git status --porcelain=v2 --branch -z` output. */
    fun parseStatusV2(raw: String): ParsedStatus {
        val tokens = raw.split(FIELD_SEP).dropLastWhile { it.isEmpty() }
        val acc = StatusRead()
        var i = 0
        while (i < tokens.size) {
            val entry = tokens[i]
            i += if (entry.startsWith("# ")) {
                acc.header(entry)
                1
            } else {
                acc.entry(entry, tokens.getOrNull(i + 1))
            }
        }
        return acc.build()
    }

    /** Parses NUL-delimited `git for-each-ref` branch output. */
    fun parseBranches(raw: String): List<GitBranch> = raw.lineSequence()
        .filter { it.isNotEmpty() }
        .mapNotNull { line ->
            val fields = line.split(FIELD_SEP)
            if (fields.size < BRANCH_FIELDS) return@mapNotNull null
            val symref = fields[BRANCH_SYMREF_INDEX]
            if (symref.isNotEmpty()) return@mapNotNull null
            val isCurrent = fields[0] == "*"
            val name = fields[1]
            val fullRef = fields[2]
            val isRemote = fullRef.startsWith("refs/remotes/")
            val upstream = fields[BRANCH_UPSTREAM_INDEX].ifEmpty { null }
            val track = fields[BRANCH_TRACK_INDEX]
            val ahead = TRACK_AHEAD.find(track)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val behind = TRACK_BEHIND.find(track)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val tipHash = fields[BRANCH_TIP_INDEX]
            GitBranch(name, isCurrent, isRemote, upstream, ahead, behind, tipHash)
        }.toList()

    /** Parses NUL-delimited `git for-each-ref` tag output. */
    fun parseTags(raw: String): List<GitTag> = raw.lineSequence()
        .filter { it.isNotEmpty() }
        .mapNotNull { line ->
            val fields = line.split(FIELD_SEP)
            if (fields.size < 2) return@mapNotNull null
            GitTag(fields[0], fields[1], fields.getOrElse(2) { "" })
        }.toList()

    /** Parses RS/NUL-delimited `git log` output. */
    fun parseCommits(raw: String, remoteNames: Set<String>): List<GitCommit> = raw.split(RECORD_SEP)
        .map { it.trimStart('\r', '\n') }
        .filter { it.isNotEmpty() }
        .mapNotNull { record ->
            val fields = record.split(FIELD_SEP)
            if (fields.size < COMMIT_FIELDS) return@mapNotNull null
            val hash = fields[0]
            val shortHash = fields[1]
            val parents = fields[2].trim().takeIf { it.isNotEmpty() }?.split(' ').orEmpty()
            val author = fields[COMMIT_AUTHOR_INDEX]
            val dateIso = fields[COMMIT_DATE_INDEX]
            val subject = fields[COMMIT_SUBJECT_INDEX]
            val refs = parseDecorations(fields.getOrElse(COMMIT_REFS_INDEX) { "" }, remoteNames)
            GitCommit(hash, shortHash, parents, author, dateIso, subject, refs)
        }

    private fun parseDecorations(raw: String, remoteNames: Set<String>): List<GitRef> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return trimmed.split(", ").mapNotNull { token ->
            when {
                token.startsWith("HEAD -> ") -> GitRef(token.removePrefix("HEAD -> "), GitRefKind.HEAD)
                token == "HEAD" -> GitRef("HEAD", GitRefKind.HEAD)
                token.startsWith("tag: ") -> GitRef(token.removePrefix("tag: "), GitRefKind.TAG)
                token.endsWith("/HEAD") -> null
                token in remoteNames -> GitRef(token, GitRefKind.REMOTE_BRANCH)
                else -> GitRef(token, GitRefKind.LOCAL_BRANCH)
            }
        }
    }

    /** Parses NUL-delimited `git diff-tree --name-status -r -M --root -z` output. */
    fun parseCommitFiles(raw: String): List<GitCommitFile> {
        val tokens = raw.split(FIELD_SEP).dropLastWhile { it.isEmpty() }
        val result = mutableListOf<GitCommitFile>()
        var i = 0
        while (i + 1 < tokens.size) {
            val code = tokens[i].firstOrNull()
            val rename = (code == 'R' || code == 'C') && i + 2 < tokens.size
            if (rename) {
                result += GitCommitFile(tokens[i + 2], ChangeKind.RENAMED, oldPath = tokens[i + 1])
                i += RENAME_TOKENS
            } else {
                val kind = code?.let(::statusCharToKind) ?: ChangeKind.MODIFIED
                result += GitCommitFile(tokens[i + 1], kind)
                i += 2
            }
        }
        return result
    }
}

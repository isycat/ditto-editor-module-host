package toolkit.files

/**
 * What writing a file whole asks of the system, step by step, [P] being how it names a file: the system's own calls in
 * a program, and in tests ones that note their order and fail where told. Each throws where it fails.
 */
internal interface WholeSteps<P> {
    /** [target]'s sibling whose name ends in [ending]. */
    fun beside(target: P, ending: String): P

    /**
     * Fails where the file at [target] was made read-only: putting another in its place asks only for its directory, so
     * the system would let it go, its mode with it.
     */
    fun refuseReadOnly(target: P)

    /** Makes [file], empty; false where something is there already. */
    fun make(file: P): Boolean

    /** When [file] last changed, in ms since 1970; null where nothing is there. */
    fun modified(file: P): Long?

    /** The time now, in ms since 1970. */
    fun now(): Long

    /** Writes the new content to [file], and where [flushed] has the disk keep it before the file is let go. */
    fun write(file: P, flushed: Boolean)

    /** Puts [from] in [to]'s place in one step. */
    fun rename(from: P, to: P)

    /** Has the disk keep the names in [target]'s directory, so a rename there lasts; nothing where its file system can't. */
    fun flushDirectory(target: P)

    /** Deletes [file] where it is there, and never throws. */
    fun drop(file: P)
}

/**
 * Writes [target] whole: beside it, then over it in one step. Where [flushed], the disk has the new content before it takes
 * the old one's place, and the new name before this returns, so a power cut after it loses nothing. Until the
 * rename a failure, one the person made read-only among them, leaves the old file as it was and nothing beside it; a directory that fails to flush after it
 * leaves the new file, and says it may not last. [temporary] is the file written beside it, one of this write's own
 * where null, so two writers of one file never mix.
 */
internal fun <P> WholeSteps<P>.writeWhole(target: P, flushed: Boolean, temporary: P? = null) {
    refuseReadOnly(target)
    val written = temporary ?: ownBeside(target)
    try {
        write(written, flushed)
        rename(written, target)
    } catch (failure: Throwable) {
        drop(written)
        throw failure
    }
    if (flushed) flushDirectory(target)
}

/**
 * A new empty file beside [target] that no other writer has: `<name>.saving`, or `<name>.<random>.saving` while another
 * has that. One a crash left goes with the next write, known by nothing having written to it for [LEFT_AFTER].
 */
internal fun <P> WholeSteps<P>.ownBeside(target: P): P {
    val usual = beside(target, SAVING)
    if (make(usual)) return usual
    val changed = modified(usual)
    if (changed != null && now() - changed > LEFT_AFTER) drop(usual)
    while (true) {
        val own = beside(target, ".${kotlin.random.Random.nextInt().toUInt().toString(36)}$SAVING")
        if (make(own)) return own
    }
}

/** How long a file being written lies untouched, in ms, before it is one a crash left: ten minutes. */
internal const val LEFT_AFTER = 600_000L

/** What a save over a read-only file says. */
internal const val READ_ONLY = "the file is read-only"

/** What a save says where the new file is in place but its directory would not flush. */
internal fun mayNotLast(path: String, why: String) = "$path was written, but may not survive a power cut: $why"

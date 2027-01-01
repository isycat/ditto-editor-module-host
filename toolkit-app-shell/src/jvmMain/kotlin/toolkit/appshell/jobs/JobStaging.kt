package toolkit.appshell.jobs

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.DosFileAttributeView

// Where a JVM job, or work without one, makes its output aside, in directories on the same disk as where it goes, put in place as it finishes.

/**
 * A new empty directory for the job to make [destination] in. As the job finishes, it takes [destination]'s place
 * (what was there before goes); where the job fails or is cancelled it is removed and [destination] is left as it
 * was. Nothing half-made is ever at [destination].
 */
fun JobContext.stage(destination: Path): Path = pathStages().stage(destination)

/**
 * A new empty directory for the job to make things in that go into [directory], which may hold others (a directory of
 * builds): as the job finishes, each thing made takes the place of the one of its name in [directory]. Where the job
 * fails or is cancelled, the things made are removed and [directory] is left as it was.
 */
fun JobContext.stageInto(directory: Path): Path = pathStages().stageInto(directory)

/**
 * Runs [work], which makes its output aside as a job does, where there is no job: as it returns, all it made takes its
 * place, or none of it where a move fails, which this then throws. Where [work] throws, a cancellation among it, what it
 * made is removed, and what was there is left as it was. [work] may suspend where the caller does; what it does that
 * cannot stop for a cancellation is kept unless it asks for one as it ends (`ensureActive`), which a job does itself.
 */
inline fun <T> staged(work: Staging.() -> T): T {
    val staging = Staging()
    var failed = false
    try {
        return staging.work()
    } catch (failure: Throwable) {
        failed = true
        throw failure
    } finally {
        // As it returns, from within the work to the caller's own caller too.
        staging.end(well = !failed)
    }
}

/** Where the work of [staged] makes its output aside. */
class Staging @PublishedApi internal constructor() {
    private val stages = PathStages()

    /** A new empty directory to make [destination] in, whole, as [JobContext.stage]'s. */
    fun stage(destination: Path): Path = stages.stage(destination)

    /** A new empty directory to make things in that go into [directory], as [JobContext.stageInto]'s. */
    fun stageInto(directory: Path): Path = stages.stageInto(directory)

    @PublishedApi
    internal fun end(well: Boolean) {
        if (!well) return stages.drop()
        try {
            stages.keep()
        } catch (failure: Throwable) {
            stages.drop()
            throw failure
        }
    }
}

private fun JobContext.pathStages(): PathStages = (stages ?: PathStages().also { stages = it }) as PathStages

/** The staging directories of a JVM job, or of [staged]'s work. */
private class PathStages : JobStages {
    /**
     * Where a job makes one output aside: [made] in a directory of its own ([directory], `.job-*`) on the same disk as
     * [destination], which the job holds locked while it runs, so another program sweeping stale ones leaves it. As
     * the job finishes, [made] goes in [destination]'s place, or, where not [whole], each thing in it into [destination].
     */
    class Staged(val directory: Path, val destination: Path, val whole: Boolean) {
        val made: Path = Files.createDirectory(directory.resolve("made"))
        private val lock = FileChannel.open(directory.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE)

        init {
            lock.tryLock() ?: throw IllegalStateException("$directory is in use")
        }

        /** Each thing made, and where it goes. */
        fun moves(): List<Pair<Path, Path>> = if (whole) listOf(made to destination)
        else Files.list(made).use { it.toList() }.map { it to destination.resolve(it.fileName.toString()) }

        fun release() = lock.close()
    }

    private val staged = ArrayList<Staged>()

    fun stage(destination: Path): Path {
        val target = destination.toAbsolutePath().normalize()
        return staged(target.parent, target, whole = true)
    }

    fun stageInto(directory: Path): Path {
        val target = directory.toAbsolutePath().normalize()
        // Inside the directory, so each thing moves into place on the same disk, whole, as one rename.
        return staged(target, target, whole = false)
    }

    private fun staged(beside: Path, destination: Path, whole: Boolean): Path {
        Files.createDirectories(beside)
        sweep(beside)
        val stage = Staged(Files.createTempDirectory(beside, PREFIX), destination, whole)
        synchronized(staged) { staged += stage }
        return stage.made
    }

    /**
     * Puts everything made in place, or nothing: each destination moves aside first, then each thing made in; where a
     * move fails, those done are undone, what was there goes back, and the failure is the job's.
     */
    override fun keep() = synchronized(staged) {
        val asides = ArrayList<Pair<Path, Path>>()
        val placed = ArrayList<Pair<Path, Path>>()
        try {
            for (stage in staged) {
                val aside = Files.createDirectory(stage.directory.resolve("aside"))
                for ((_, destination) in stage.moves()) {
                    if (!Files.exists(destination)) continue
                    val moved = aside.resolve(destination.fileName.toString())
                    Files.move(destination, moved, StandardCopyOption.ATOMIC_MOVE)
                    asides += destination to moved
                }
            }
            for (stage in staged) for ((made, destination) in stage.moves()) {
                Files.move(made, destination, StandardCopyOption.ATOMIC_MOVE)
                placed += made to destination
            }
        } catch (failure: Exception) {
            for ((made, destination) in placed.asReversed()) runCatching { Files.move(destination, made, StandardCopyOption.ATOMIC_MOVE) }
            for ((destination, moved) in asides.asReversed()) runCatching { Files.move(moved, destination, StandardCopyOption.ATOMIC_MOVE) }
            throw failure
        }
        for (stage in staged) {
            stage.release()
            removeTree(stage.directory)
        }
        staged.clear()
    }

    override fun drop() = synchronized(staged) {
        for (stage in staged) {
            stage.release()
            removeTree(stage.directory)
        }
        staged.clear()
    }

    companion object {
        const val PREFIX = ".job-"
        const val LOCK = "job.lock"

        /**
         * Removes the staging directories in [directory] that no job holds: those of a program that stopped mid-job, which
         * nothing else would remove.
         */
        fun sweep(directory: Path) {
            val stale = Files.list(directory).use { entries -> entries.filter { it.fileName.toString().startsWith(PREFIX) && Files.isDirectory(it) }.toList() }
            for (left in stale) {
                val free = runCatching {
                    FileChannel.open(left.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { it.tryLock()?.also { lock -> lock.release() } != null }
                }.getOrDefault(false)
                if (free) removeTree(left)
            }
        }
    }
}

/**
 * Removes [directory] and all in it, as far as it can: what is in use stays, and the rest goes. Read-only files go too (git's
 * objects, a copied asset), which Windows refuses to delete as they are: Java's own File.delete took the mark off them up to
 * Java 24, and since Java 25 leaves them. A link goes, never what it leads to.
 */
private fun removeTree(directory: Path) {
    fun remove(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (_: IOException) {
            runCatching {
                Files.getFileAttributeView(path, DosFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)?.setReadOnly(false)
                Files.deleteIfExists(path)
            }
        }
    }
    runCatching {
        Files.walkFileTree(directory, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                // Windows' junctions, which Java tells as directories that are also something else.
                if (!attrs.isOther) return FileVisitResult.CONTINUE
                remove(dir)
                return FileVisitResult.SKIP_SUBTREE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult = FileVisitResult.CONTINUE.also { remove(file) }
            override fun visitFileFailed(file: Path, failure: IOException): FileVisitResult = FileVisitResult.CONTINUE.also { remove(file) }
            override fun postVisitDirectory(dir: Path, failure: IOException?): FileVisitResult = FileVisitResult.CONTINUE.also { remove(dir) }
        })
    }
}

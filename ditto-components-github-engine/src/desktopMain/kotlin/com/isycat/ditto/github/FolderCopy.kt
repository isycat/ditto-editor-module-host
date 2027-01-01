package com.isycat.ditto.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import kotlin.coroutines.CoroutineContext

/** The working copy of the repository [name] in a directory of its own in [folder], and the files read of it, each by its content's name. */
class FolderCopy(folder: FilePath, name: String, private val on: CoroutineContext = Dispatchers.IO) : KeptCopy {
    private val own = folder.resolve(name)
    private val file = own.resolve("copy.json")

    override suspend fun copy(): WorkingCopy? = readOrNull(file)?.let { Json.decodeFromString(it.decodeToString()) }

    override suspend fun keep(copy: WorkingCopy) = withContext(on) { Disk.write(file, Json.encodeToString(copy).encodeToByteArray()) }

    override suspend fun content(blob: String): ByteArray? = readOrNull(contentOf(blob))

    override suspend fun keep(blob: String, content: ByteArray) = withContext(on) { Disk.write(contentOf(blob), content) }

    override suspend fun drop(blobs: Set<String>) = withContext(on) { blobs.forEach { Disk.delete(contentOf(it)) } }

    override suspend fun forget() = withContext(on) { deleteWhole(own) }

    private fun contentOf(blob: String): FilePath {
        require(blob.isNotEmpty() && blob.all(Char::isLetterOrDigit)) { "$blob names no content" }
        return own.resolve("contents").resolve(blob)
    }

    private suspend fun readOrNull(at: FilePath): ByteArray? = withContext(on) { if (Disk.kind(at) == null) null else Disk.read(at) }
}

/** Deletes what is at [path], a directory with all in it; a link alone, never what it leads to. */
internal fun deleteWhole(path: FilePath) {
    val there = Disk.stat(path) ?: return
    if (there.kind == FileKind.DIRECTORY) Disk.list(path).forEach { deleteWhole(it.path) }
    Disk.delete(path)
}

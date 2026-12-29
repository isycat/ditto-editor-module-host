@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import platform.windows.CreateEventW
import platform.windows.DWORDVar
import platform.windows.GetHandleInformation
import toolkit.pictures.PictureHandles
import toolkit.pictures.SharedPictures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private lateinit var handles: List<COpaquePointer?>

/** What OpenGL was asked for, each with whether all the picture's handles were open then. */
private val asked = ArrayList<Pair<String, Boolean>>()

private fun asked(what: String) {
    asked += what to handles.all(::isOpen)
}

private fun isOpen(handle: COpaquePointer?): Boolean = memScoped { GetHandleInformation(handle, alloc<DWORDVar>().ptr) != 0 }

/** What the next import is to fail with. */
private var error = 0u

/** A picture's Windows handles are taken once, open for as long as it may be shown again, and closed once. */
class ImportedHandlesTest {
    private val functions = mapOf<String, COpaquePointer>(
        "glGetError" to staticCFunction { -> error.also { error = 0u } },
        "glCreateMemoryObjectsEXT" to staticCFunction { _: Int, name: CPointer<UIntVar> -> name.pointed.value = 1u },
        "glMemoryObjectParameterivEXT" to staticCFunction { _: UInt, _: UInt, _: CPointer<IntVar> -> },
        "glImportMemoryWin32HandleEXT" to staticCFunction { _: UInt, _: ULong, _: UInt, _: COpaquePointer? -> asked("memory") },
        "glGenTextures" to staticCFunction { _: Int, name: CPointer<UIntVar> -> name.pointed.value = 2u },
        "glBindTexture" to staticCFunction { _: UInt, _: UInt -> },
        "glTexStorageMem2DEXT" to staticCFunction { _: UInt, _: Int, _: UInt, _: Int, _: Int, _: UInt, _: ULong -> asked("texture") },
        "glGenSemaphoresEXT" to staticCFunction { _: Int, name: CPointer<UIntVar> -> name.pointed.value = 3u },
        "glImportSemaphoreWin32HandleEXT" to staticCFunction { _: UInt, _: UInt, _: COpaquePointer? -> asked("semaphore") },
        "glDeleteTextures" to staticCFunction { _: Int, _: CPointer<UIntVar> -> asked("no texture") },
        "glDeleteSemaphoresEXT" to staticCFunction { _: Int, _: CPointer<UIntVar> -> asked("no semaphore") },
        "glDeleteMemoryObjectsEXT" to staticCFunction { _: Int, _: CPointer<UIntVar> -> asked("no memory") },
    )
    private val gl = SharingGl(functions)

    private class Drawn : SharedPictures.Picture {
        override val width = 32
        override val height = 32
        override val memorySize = 4096L
        override var retired = false
        var taken = 0
        override fun takeHandles() = SharedPictures.Handles(handles[0].toLong(), handles[1].toLong(), handles[2].toLong()).also { taken++ }
    }

    @Test
    fun theHandlesStayOpenUntilThePictureNeverComesAgain() {
        handles = List(3) { CreateEventW(null, 0, 0, null) }
        val picture = Drawn()
        val kept = PictureHandles(WindowsHandles)
        repeat(3) {
            asked.clear()
            assertNotNull(gl.imports(32, 32, 4096L, kept.of(picture)))
            assertEquals(listOf("memory" to true, "texture" to true, "semaphore" to true, "semaphore" to true), asked)
            kept.letGo(picture)
            assertTrue(handles.all(::isOpen), "view $it closed, to be opened again")
        }
        assertEquals(1, picture.taken)
        picture.retired = true
        assertFalse(kept.sweep())
        assertFalse(handles.any(::isOpen), "closed after")
    }

    @Test
    fun aFailedImportLeavesNothing() {
        handles = List(3) { CreateEventW(null, 0, 0, null) }
        val failing = SharingGl(failing())
        asked.clear()
        assertNull(failing.imports(32, 32, 4096L, Drawn().takeHandles()))
        assertEquals(listOf("no texture", "no semaphore", "no semaphore", "no memory"), asked.map { it.first }.takeLast(4))
        for (handle in handles) WindowsHandles.close(handle.toLong())
    }

    /** As [functions], its texture made with an error. */
    private fun failing() = functions + ("glTexStorageMem2DEXT" to staticCFunction { _: UInt, _: Int, _: UInt, _: Int, _: Int, _: UInt, _: ULong -> error = 0x501u })
}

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
import toolkit.pictures.SharedPictures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private lateinit var handles: List<COpaquePointer?>

/** What OpenGL was asked for, each with whether all the picture's handles were open then. */
private val asked = ArrayList<Pair<String, Boolean>>()

private fun asked(what: String) {
    asked += what to handles.all(::isOpen)
}

private fun isOpen(handle: COpaquePointer?): Boolean = memScoped { GetHandleInformation(handle, alloc<DWORDVar>().ptr) != 0 }

/** OpenGL imports a Windows handle and leaves it open: the program closes it, once the texture and the semaphores are made. */
class ImportedHandlesTest {
    private val gl = SharingGl(
        mapOf(
            "glCreateMemoryObjectsEXT" to staticCFunction { _: Int, name: CPointer<UIntVar> -> name.pointed.value = 1u },
            "glMemoryObjectParameterivEXT" to staticCFunction { _: UInt, _: UInt, _: CPointer<IntVar> -> },
            "glImportMemoryWin32HandleEXT" to staticCFunction { _: UInt, _: ULong, _: UInt, _: COpaquePointer? -> asked("memory") },
            "glGenTextures" to staticCFunction { _: Int, name: CPointer<UIntVar> -> name.pointed.value = 2u },
            "glBindTexture" to staticCFunction { _: UInt, _: UInt -> },
            "glTexStorageMem2DEXT" to staticCFunction { _: UInt, _: Int, _: UInt, _: Int, _: Int, _: UInt, _: ULong -> asked("texture") },
            "glGenSemaphoresEXT" to staticCFunction { _: Int, name: CPointer<UIntVar> -> name.pointed.value = 3u },
            "glImportSemaphoreWin32HandleEXT" to staticCFunction { _: UInt, _: UInt, _: COpaquePointer? -> asked("semaphore") },
        ),
    )

    @Test
    fun closesTheHandlesOnceEverythingIsMadeOfThem() {
        asked.clear()
        handles = List(3) { CreateEventW(null, 0, 0, null) }
        assertTrue(handles.all(::isOpen))
        gl.imports(32, 32, 4096L, SharedPictures.Handles(handles[0].toLong(), handles[1].toLong(), handles[2].toLong()))
        assertEquals(listOf("memory" to true, "texture" to true, "semaphore" to true, "semaphore" to true), asked)
        assertFalse(handles.any(::isOpen), "closed after")
    }
}

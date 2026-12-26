@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toLong
import platform.windows.CreateEventW
import platform.windows.DWORDVar
import platform.windows.GetHandleInformation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val importedOpen = ArrayList<Boolean>()

private fun isOpen(handle: COpaquePointer?): Boolean = memScoped { GetHandleInformation(handle, alloc<DWORDVar>().ptr) != 0 }

/** OpenGL imports a Windows handle and leaves it open: the import closes it, after OpenGL has read it. */
class ImportedHandlesTest {
    private val gl = SharingGl(
        mapOf(
            "glImportMemoryWin32HandleEXT" to staticCFunction { _: UInt, _: ULong, _: UInt, handle: COpaquePointer? -> importedOpen += isOpen(handle) },
            "glImportSemaphoreWin32HandleEXT" to staticCFunction { _: UInt, _: UInt, handle: COpaquePointer? -> importedOpen += isOpen(handle) },
        ),
    )

    @Test
    fun closesTheHandlesOnceImported() {
        importedOpen.clear()
        val memory = CreateEventW(null, 0, 0, null)
        val semaphore = CreateEventW(null, 0, 0, null)
        assertTrue(isOpen(memory) && isOpen(semaphore))
        gl.importMemory(1u, 4096L, memory.toLong())
        gl.importSemaphore(1u, semaphore.toLong())
        assertEquals(listOf(true, true), importedOpen, "open as OpenGL imports them")
        assertFalse(isOpen(memory), "the memory's")
        assertFalse(isOpen(semaphore), "the semaphore's")
    }
}

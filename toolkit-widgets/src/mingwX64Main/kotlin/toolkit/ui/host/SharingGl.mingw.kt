@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import platform.windows.CloseHandle
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW
import platform.windows.wglGetProcAddress

// WGL hands out a context's extension functions and those past OpenGL 1.1 (wglGetProcAddress); 1.1's own come from
// opengl32.dll itself, as Windows documents.
private val opengl32 by lazy { LoadLibraryW("opengl32.dll") }

internal actual fun glFunction(name: String): COpaquePointer? {
    val found = wglGetProcAddress(name)?.reinterpret<kotlinx.cinterop.CPointed>()
    // wglGetProcAddress answers 1, 2, 3 or -1 for some names it has no function for, as well as null.
    val address = found?.rawValue?.toLong() ?: 0L
    if (address !in listOf(0L, 1L, 2L, 3L, -1L)) return found
    return opengl32?.let { GetProcAddress(it, name) }?.reinterpret()
}

internal actual val glHandleType: UInt = GL_HANDLE_TYPE_OPAQUE_WIN32_EXT

internal actual val glImportExtensions: List<String> = listOf("GL_EXT_memory_object_win32", "GL_EXT_semaphore_win32")

internal actual val importFunctions: List<String> = listOf("glImportMemoryWin32HandleEXT", "glImportSemaphoreWin32HandleEXT")

// OpenGL does not own a Windows handle it imports (EXT_external_objects_win32), and NVIDIA's driver closes none (measured on
// 621.14, for memory and semaphores): each is closed here once the texture and the semaphores are made ([SharingGl.imports]),
// what it names living on in the objects OpenGL made of it.
internal actual fun closeImported(handle: Long) {
    CloseHandle(handle.toCPointer())
}

internal actual fun importMemoryHandle(gl: SharingGl, memory: UInt, size: Long, handle: Long) {
    gl.named<(UInt, ULong, UInt, COpaquePointer?) -> Unit>("glImportMemoryWin32HandleEXT")(memory, size.toULong(), glHandleType, handle.toCPointer())
}

internal actual fun importSemaphoreHandle(gl: SharingGl, semaphore: UInt, handle: Long) {
    gl.named<(UInt, UInt, COpaquePointer?) -> Unit>("glImportSemaphoreWin32HandleEXT")(semaphore, glHandleType, handle.toCPointer())
}

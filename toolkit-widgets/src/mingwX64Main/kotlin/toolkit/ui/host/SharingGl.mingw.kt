@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import platform.windows.CloseHandle
import platform.windows.DUPLICATE_SAME_ACCESS
import platform.windows.DuplicateHandle
import platform.windows.GetCurrentProcess
import platform.windows.GetProcAddress
import platform.windows.HANDLEVar
import platform.windows.LoadLibraryW
import platform.windows.wglGetProcAddress
import toolkit.pictures.PictureHandles
import toolkit.pictures.SharedPictures
import kotlin.native.ref.WeakReference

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

// OpenGL does not own a Windows handle it imports (EXT_external_objects_win32).
internal actual val systemHandles: PictureHandles.System? = WindowsHandles

/** This process's Windows handles. */
internal object WindowsHandles : PictureHandles.System {
    // Not in kernel32, nor in what Kotlin links against.
    private val compare = checkNotNull(GetProcAddress(LoadLibraryW("kernelbase.dll"), "CompareObjectHandles")).reinterpret<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>()

    override fun twin(handle: Long): Long = memScoped {
        val made = alloc<HANDLEVar>()
        val done = DuplicateHandle(GetCurrentProcess(), handle.toCPointer(), GetCurrentProcess(), made.ptr, 0u, 0, DUPLICATE_SAME_ACCESS.toUInt())
        if (done != 0) made.value.toLong() else 0L
    }

    override fun same(one: Long, other: Long): Boolean = compare(one.toCPointer(), other.toCPointer()) != 0

    override fun close(handle: Long) {
        CloseHandle(handle.toCPointer())
    }

    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    override fun weakly(picture: SharedPictures.Picture): () -> SharedPictures.Picture? = WeakReference(picture)::get
}

internal actual fun importMemoryHandle(gl: SharingGl, memory: UInt, size: Long, handle: Long) {
    gl.named<(UInt, ULong, UInt, COpaquePointer?) -> Unit>("glImportMemoryWin32HandleEXT")(memory, size.toULong(), glHandleType, handle.toCPointer())
}

internal actual fun importSemaphoreHandle(gl: SharingGl, semaphore: UInt, handle: Long) {
    gl.named<(UInt, UInt, COpaquePointer?) -> Unit>("glImportSemaphoreWin32HandleEXT")(semaphore, glHandleType, handle.toCPointer())
}

@file:OptIn(ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package toolkit.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import platform.windows.GetLastError
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW

/** [programDirectory] asked in the library the test loads: its UTF-8 in [into], [size] bytes. */
@CName("probe_program_directory")
fun probeProgramDirectory(into: CPointer<ByteVar>, size: Int) {
    val text = programDirectory()?.text.orEmpty().encodeToByteArray()
    check(text.size < size)
    text.forEachIndexed { i, byte -> into[i] = byte }
    into[text.size] = 0
}

class ProgramDirectoryTest {
    @Test
    fun aPluginsLibraryIsAnsweredTheProgramsDirectory() = memScoped {
        val library = assertNotNull(NativeFiles.environment("PROGRAM_PROBE"), "the build names the library")
        val program = assertNotNull(programDirectory())
        assertNotEquals(program, FilePath.of(library).parent, "the library is in a directory of its own")
        val loaded = assertNotNull(LoadLibraryW(library), "LoadLibraryW: ${GetLastError()}")
        val ask = assertNotNull(GetProcAddress(loaded, "probe_program_directory"))
            .reinterpret<CFunction<(CPointer<ByteVar>, Int) -> Unit>>()
        val answer = allocArray<ByteVar>(4096)
        ask(answer, 4096)
        assertEquals(program.text, answer.toKString())
    }
}

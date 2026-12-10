@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.libraries

import kotlinx.cinterop.CFunction
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import toolkit.files.FilePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeLibraryTest {
    @Test
    fun aSystemLibraryLoadsAndItsFunctionIsCalled() {
        val library = openSystemLibrary()
        try {
            val function = library.function(SYSTEM_FUNCTION)!!.reinterpret<CFunction<() -> Int>>()
            assertEquals(processId(), function())
            assertNull(library.function("toolkit_no_such_function"))
        } finally {
            library.close()
        }
    }

    @Test
    fun aMissingLibrarySaysSo() {
        val missing = FilePath.of(programDirectoryOrRoot() + "/toolkit-no-such-library.bin")
        val problem = assertFailsWith<NativeLibraryProblem> { NativeLibrary.load(missing) }
        assertTrue("is not there" in problem.message.orEmpty(), problem.message)
    }

    @Test
    fun aFileThatIsNoLibrarySaysTheSystemsReason() {
        val problem = assertFailsWith<NativeLibraryProblem> { NativeLibrary.load(notALibrary()) }
        assertTrue("did not load: " in problem.message.orEmpty() && !problem.message.orEmpty().endsWith("did not load: "), problem.message)
    }

    @Test
    fun aLibraryNotBesideTheProgramIsNotFound() {
        assertNull(NativeLibraries.file("toolkit-no-such-library"))
        assertFailsWith<NativeLibraryProblem> { NativeLibrary.load("toolkit-no-such-library") }
    }

    private fun programDirectoryOrRoot(): String = toolkit.files.programDirectory()?.text ?: "/"
}

/** A function of [openSystemLibrary]'s that gives the process's id and takes nothing. */
internal expect val SYSTEM_FUNCTION: String

/** A library every machine of this system has, loaded as a program's are. */
internal expect fun openSystemLibrary(): NativeLibrary

internal expect fun processId(): Int

/** A file that is there and is no library: the test program's own executable is one on no system that loads it. */
internal expect fun notALibrary(): FilePath

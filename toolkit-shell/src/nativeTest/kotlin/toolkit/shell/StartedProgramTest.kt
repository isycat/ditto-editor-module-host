package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Which file a program's name is ([findProgram]), and the line Windows starts one by ([windowsProgramLine]). */
class StartedProgramTest {
    private fun windows(name: String, vararg files: String, directory: String? = null) =
        findProgram(name, directory, "C:\\Windows\\;;\"C:\\VS Code\\bin\"", windows = true) { it in files }

    @Test
    fun windowsFindsABatchFileByItsBareName() {
        assertEquals("C:\\VS Code\\bin/code.cmd", windows("code", "C:\\VS Code\\bin/code", "C:\\VS Code\\bin/code.cmd"), "never the shell script beside it")
        assertEquals("C:\\VS Code\\bin/idea.exe", windows("idea", "C:\\VS Code\\bin/idea.bat", "C:\\VS Code\\bin/idea.exe"))
        assertEquals("D:/idea/bin/idea64.exe", windows("D:/idea/bin/idea64.exe", "D:/idea/bin/idea64.exe", directory = "D:/w"))
        assertEquals("D:/w/gradlew.bat", windows("./gradlew", "D:/w/./gradlew.bat", directory = "D:/w")?.replace("/./", "/"))
        assertNull(windows("calc", "calc.exe"), "not looked for where the program runs")
    }

    @Test
    fun aNameIsLookedForInPathAndAPathIsTaken() {
        fun find(name: String, vararg files: String) = findProgram(name, "/home/w", "/usr/bin:/opt/idea/", windows = false) { it in files }
        assertEquals("/opt/idea/idea", find("idea", "/opt/idea/idea"))
        assertEquals("/home/w/bin/idea", find("bin/idea", "/home/w/bin/idea"))
        assertEquals("/x/idea", find("/x/idea", "/x/idea"))
        assertNull(find("idea", "idea", "/home/w/idea"))
        assertNull(find("", "/usr/bin/"))
    }

    @Test
    fun aBatchFileIsGivenNoWordAsACommand() {
        val cmd = "C:\\Windows\\system32\\cmd.exe"
        assertEquals(
            "$cmd /e:ON /v:OFF /d /c \"\"C:\\VS Code\\code.cmd\" \"-g\" \"D:\\a&calc.kt:3\" \"%%cd:~,%PATH%%cd:~,%\" \"say \"\"hi\"\"\" \"D:\\w\\\\\"\"",
            windowsProgramLine("C:/VS Code/code.cmd", listOf("-g", "D:\\a&calc.kt:3", "%PATH%", "say \"hi\"", "D:\\w\\"), cmd),
        )
        assertEquals("C:\\idea64.exe --line 3 D:/a&b.kt", windowsProgramLine("C:/idea64.exe", listOf("--line", "3", "D:/a&b.kt"), cmd))
        assertFailsWith<IllegalArgumentException> { windowsProgramLine("C:/code.cmd", listOf("a\nb"), cmd) }
    }
}

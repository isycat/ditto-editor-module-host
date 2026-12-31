package toolkit.appshell

import toolkit.files.Disk
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.shell.FileOpener
import toolkit.shell.FileType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileTypesWindowsTest {
    @Test
    fun associatesDefaultAndOpenWithAndUsesDocIcon() {
        Product.start("testprod", "testco")
        val store = LinkedHashMap<Pair<String, String?>, String>()
        var notified = 0
        val launcher = FilePath.of("C:\\Apps\\myide.exe")
        val docIcon = "C:\\Apps\\testprod-doc.ico"
        val system = WindowsNativeFileTypes(
            readValue = { k, n -> store[k to n] },
            readChosen = { null },
            writeValues = { entries -> entries.forEach { store[it.key to it.name] = it.data } },
            notifyShell = { notified++ },
            isFile = { it.equals(docIcon, ignoreCase = true) },
        )

        val defaultOpener = object : FileOpener {
            override val id = "script"
            override val name = "MyIDE"
            override val fileTypes = listOf(FileType("kotl", "kotl script", "text/x-kotl", "com.example.kotl"))
            override val takesDefault = true
        }
        assertFalse(system.associated(defaultOpener, launcher))
        val changed = system.associate(defaultOpener, launcher)
        assertTrue(changed.isNotEmpty())
        assertEquals(1, notified)
        assertEquals("testprod.script.kotl", store[".kotl" to null])
        assertEquals("text/x-kotl", store[".kotl" to "Content Type"])
        assertEquals("\"$docIcon\",0", store["testprod.script.kotl\\DefaultIcon" to null])
        assertEquals("\"C:\\Apps\\myide.exe\" \"%1\"", store["testprod.script.kotl\\shell\\open\\command" to null])
        assertTrue(system.associated(defaultOpener, launcher))
        assertTrue(system.associate(defaultOpener, launcher).isEmpty())
        assertEquals(1, notified)

        val openWithOpener = object : FileOpener {
            override val id = "code"
            override val name = "MyIDE"
            override val fileTypes = listOf(FileType("kt", "Kotlin source", "text/x-kotlin", "org.kotlinlang.kotlin", declares = false))
            override val takesDefault = false
        }
        assertFalse(system.associated(openWithOpener, launcher))
        system.associate(openWithOpener, launcher)
        assertEquals(null, store[".kt" to null])
        assertEquals("", store[".kt\\OpenWithProgids" to "testprod.code.kt"])
        assertTrue(system.associated(openWithOpener, launcher))
    }

    @Test
    fun aSingleFilesDocumentIconIsKeptWhereANewVersionLeavesIt() {
        Product.start("testprod", "testco")
        val scratch = Disk.temporaryDirectory("doc-icon")
        val inside = scratch.resolve("document-icon.ico")
        val place = scratch.resolve("kept/icons/testprod-doc.ico")
        try {
            Disk.write(inside, byteArrayOf(1))
            val store = LinkedHashMap<Pair<String, String?>, String>()
            fun system(program: FilePath?) = WindowsNativeFileTypes(
                readValue = { k, n -> store[k to n] },
                readChosen = { null },
                writeValues = { entries -> entries.forEach { store[it.key to it.name] = it.data } },
                notifyShell = {},
                isFile = { false },
                program = { program },
                iconPlace = { place },
            )
            val launcher = FilePath.of("C:\\Apps\\myide.exe")
            val opener = object : FileOpener {
                override val id = "script"
                override val name = "MyIDE"
                override val fileTypes = listOf(FileType("kotl", "kotl script", "text/x-kotl", "com.example.kotl"))
            }
            val icon = "testprod.script.kotl\\DefaultIcon" to null
            // Made the opener by an earlier host, with the launcher's icon.
            system(null).associate(opener, launcher)
            assertEquals("\"C:\\Apps\\myide.exe\",0", store[icon])
            val now = system(scratch)
            now.tidy(opener, launcher)
            assertEquals("\"${place.text.replace('/', '\\')}\",0", store[icon])
            assertTrue(now.associated(opener, launcher))
            Disk.write(inside, byteArrayOf(2))
            now.tidy(opener, launcher)
            assertEquals(2, Disk.read(place).single())
        } finally {
            for (path in listOf(inside, place, scratch.resolve("kept/icons"), scratch.resolve("kept"), scratch)) runCatching { Disk.delete(path) }
        }
    }

    @Test
    fun reportsUserChoiceConflictWithGuidance() {
        Product.start("testprod", "testco")
        val store = LinkedHashMap<Pair<String, String?>, String>()
        val launcher = FilePath.of("C:\\Apps\\myide.exe")
        val system = WindowsNativeFileTypes(
            readValue = { k, n -> store[k to n] },
            readChosen = { ext -> if (ext == ".kotl") "OtherApp.kotl" else null },
            writeValues = { entries -> entries.forEach { store[it.key to it.name] = it.data } },
            notifyShell = {},
            isFile = { false },
        )
        val opener = object : FileOpener {
            override val id = "script"
            override val name = "MyIDE"
            override val fileTypes = listOf(FileType("kotl", "kotl script", "text/x-kotl", "com.example.kotl"))
            override val takesDefault = true
        }
        assertFalse(system.associated(opener, launcher))
        val err = kotlin.runCatching { system.associate(opener, launcher) }.exceptionOrNull()
        assertTrue(err is IllegalStateException && ".kotl" in err.message.orEmpty())
        assertEquals("", store[".kotl\\OpenWithProgids" to "testprod.script.kotl"])
    }
}

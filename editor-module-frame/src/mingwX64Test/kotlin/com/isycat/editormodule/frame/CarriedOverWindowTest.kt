@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Carried
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.DropEffect
import com.isycat.editormodule.LetGo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cValue
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.value
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import kotlinx.coroutines.delay
import platform.windows.*

/** What Windows tells a native window of a drag, called as OLE calls it: the window's own drop target, given the clipboard's data. */
class CarriedOverWindowTest {
    private val said = mutableListOf<String>()

    private val target = object : CarryTarget {
        override fun over(what: Carried, at: Offset): DropEffect {
            said += "over ${what.files?.map { it.name }} ${what.text}"
            return if (at.x < 50) DropEffect.NONE else DropEffect.LINK
        }
        override fun left() { said += "left" }
        override fun dropped(what: LetGo, at: Offset): Boolean = said.add("has ${what.files.map { it.name }} ${what.text} ${at.x.toInt()}")
    }

    @Test
    fun filesAndTextAreKnownBeforeTheyAreLetGoAndAnswered() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        var done = false
        var hwnd = 0L
        ComposeNativeFrames().window("Carried", DpSize(400.dp, 300.dp), null, {}, { hwnd = it.id.toLong() }) { quit ->
            Box(Modifier.fillMaxSize().then(remember { Modifier.filesCarried(target) }))
            LaunchedEffect(Unit) {
                try {
                    delay(500)
                    clipboard(CF_HDROP.toUInt(), dropFiles("C:\\pictures\\cat.png"))
                    assertEquals(listOf(DROPEFFECT_LINK, DROPEFFECT_NONE, DROPEFFECT_LINK), drag(hwnd, DROPEFFECT_COPY or DROPEFFECT_LINK))
                    assertEquals("over [cat.png] false", said.first())
                    assertEquals("has [cat.png] null 100", said.last())
                    said.clear()
                    clipboard(CF_UNICODETEXT.toUInt(), utf16("two\r\nwords"))
                    assertEquals(listOf(DROPEFFECT_COPY, DROPEFFECT_NONE, DROPEFFECT_COPY), drag(hwnd, DROPEFFECT_COPY), "a copy where the source allows no link")
                    assertEquals("over [] true", said.first())
                    assertEquals("has [] two\nwords 100", said.last())
                    done = true
                } catch (thrown: Throwable) {
                    failure = thrown
                } finally {
                    quit()
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the test ran to its end")
    }

    /** Carries the clipboard's data over the window, 100 from its left, then 10, then lets it go 100 from there; what each is answered. */
    private fun drag(hwnd: Long, allowed: Int): List<Int> = memScoped {
        val window: HWND = hwnd.toCPointer()!!
        val takes = checkNotNull(GetPropW(window, "OleDropTargetInterface")) { "the window takes no drops" }.reinterpret<IDropTarget>()
        val held = alloc<CPointerVar<IDataObject>>()
        check(OleGetClipboard(held.ptr) == S_OK)
        val data = held.value!!
        val corner = alloc<POINT>()
        ClientToScreen(window, corner.ptr)
        fun place(across: Int) = cValue<POINTL> { x = corner.x + across; y = corner.y + 100 }
        val calls = takes.pointed.lpVtbl!!.pointed
        val effect = alloc<DWORDVar>()
        fun answered(call: () -> Unit): Int {
            effect.value = allowed.toUInt()
            call()
            return effect.value.toInt()
        }
        val answers = listOf(
            answered { calls.DragEnter!!(takes, data, 0u, place(100), effect.ptr) },
            answered { calls.DragOver!!(takes, 0u, place(10), effect.ptr) },
            answered { calls.Drop!!(takes, data, 0u, place(100), effect.ptr) },
        )
        data.pointed.lpVtbl!!.pointed.Release!!(data)
        answers
    }

    private fun clipboard(format: UInt, bytes: ByteArray) {
        check(OpenClipboard(null) != 0)
        EmptyClipboard()
        val memory = GlobalAlloc(GMEM_MOVEABLE.toUInt(), bytes.size.toULong())
        val to = GlobalLock(memory)!!.reinterpret<kotlinx.cinterop.ByteVar>()
        for (i in bytes.indices) to[i] = bytes[i]
        GlobalUnlock(memory)
        SetClipboardData(format, memory)
        CloseClipboard()
    }

    private fun utf16(text: String): ByteArray = (text + '\u0000').flatMap { listOf(it.code.toByte(), (it.code shr 8).toByte()) }.toByteArray()

    /** A DROPFILES of [path]: its header of 20 bytes, saying that names in UTF-16 follow, and the names, an empty one last. */
    private fun dropFiles(path: String): ByteArray = ByteArray(20).also { it[0] = 20; it[16] = 1 } + utf16(path) + ByteArray(2)
}

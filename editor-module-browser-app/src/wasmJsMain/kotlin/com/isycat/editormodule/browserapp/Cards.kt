@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.editormodule.browserapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.SaveOutcome
import com.isycat.editormodule.extension.TextSnapshot
import com.isycat.editormodule.frame.PageGuest
import com.isycat.editormodule.frame.behindInterface
import com.isycat.editormodule.frame.runBrowserEditor
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.sample.NoteModule
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import toolkit.appshell.PreferencesPage
import toolkit.appshell.interfaceSection
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.files.FilePath
import toolkit.ui.Button
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.MenuItem
import toolkit.ui.SearchKind
import toolkit.ui.SearchResult
import toolkit.ui.TextInput
import toolkit.ui.windowDensity
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

/**
 * Notes with Cards as its guest (docs/page-guests.md), what `.github/scripts/page-guest.mjs` checks: another copy of this
 * page's program beside the page, which runs as Cards where it is one.
 */
internal fun runNotesWithCards() {
    val cards = PageGuest("./guest/cards.mjs")
    val type = cards.fileType("test.card", "cards", Icons.File, listOf("card"))
    val module = object : EditorExtension {
        override val id = "test.cards-in-notes"
        override val name = "Cards"
        override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = host.files(type)
    }
    val program = EditorProgram(
        id = "notes", name = "Notes", splits = true,
        menu = { state -> listOf(MenuItem("New card") { state.new(type) }) },
        menuOrder = { state, rows -> if (cards.holds(state.front)) cards.menu(rows) + rows.program + rows.close else rows.standard() },
        searchables = { cards.searchables() },
        pages = { state -> listOf(PreferencesPage.of("General", Icons.Settings, "The interface") { listOf(interfaceSection(state.settings.interfaceSettings)) }) + cards.pages() },
        start = { state -> Start(state) { Button("New card") { state.new(type) } } },
    )
    runBrowserEditor(program, listOf(NoteModule(), module), makeDocuments = { session -> session.standardDocuments().also(::tell) })
}

/** Has the page say what its window holds, for what checks it: `notesWindow()`. */
private fun tell(state: HostDocuments) = telling {
    val front = state.front
    (state.documents.map { (if (it === front) "*" else "") + it.title + (if (it.dirty) "!" else "") + "|" + it.file?.text + "|" + it.undo?.undoLabel } + listOfNotNull(state.problem?.let { "problem: $it" }, state.asking?.let { "asking" }))
        .joinToString("\n")
}

private fun telling(what: () -> String): Unit = js("{ globalThis.notesWindow = what; }")

/** Cards, a program with what Notes has not: a field, keys and a canvas of its own, a second document of one file, and settings. */
internal fun runCards() = runBrowserEditor(
    EditorProgram(
        id = "cards", name = "Cards",
        menuOrder = { state, rows -> listOf(rows.save.shownAs("Save card"), rows.recent.shownAs("Recent"), MenuItem("Shuffle") { (state.front as? Card)?.put("shuffled") }) },
        start = { state -> Start(state) { Button("New card") { state.new(CardType) } } },
        searchables = { state -> listOfNotNull((state.front as? Card)?.let { card -> SearchResult("Turn ${card.title}", "", SearchKind.COMMAND, Icons.File) { card.put("turned") } }) },
    ),
    listOf(CardModule),
    makeDocuments = { session -> session.standardDocuments().also(::tell) },
)

internal object CardModule : EditorExtension {
    override val id = "test.cards"
    override val name = "Cards"
    override val apiVersion = com.isycat.editormodule.extension.EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) {
        host.files(CardType)
        host.preferences(PreferencesPage("Cards", Icons.Settings, "How cards are dealt") { modifier -> Column(modifier.padding(40.dp)) { Label("Dealt face up") } })
    }
}

private object CardType : FileDocumentType {
    override val id = "test.card"
    override val name = "cards"
    override val icon = Icons.File
    override val extensions = listOf("card")
    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument {
        val text = context.files.read(file).decodeToString()
        require(text != "broken") { "it is torn" }
        return Card(context, file, text, untitled = false)
    }

    override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument {
        val text = context.files.read(copy).decodeToString()
        return Card(context, file ?: FilePath.of("/Untitled.card"), "", untitled = file == null).also { it.put(text) }
    }

    override fun new(context: DocumentContext): EditorDocument = Card(context, FilePath.of("/Untitled.card"), "", untitled = true)
}

private val CARD = KeyContext("card", "Card")

internal class Card(private val context: DocumentContext, file: FilePath, text: String, untitled: Boolean) : EditorDocument {
    override var file by mutableStateOf(file)
    override var untitled by mutableStateOf(untitled)
    var text by mutableStateOf(text)
    private var saved by mutableStateOf(text)
    override val title get() = file.name
    override val dirty get() = text != saved
    override val undo = UndoStack()

    fun put(now: String) {
        val before = text
        undo.perform(object : Edit {
            override val name = "Write $now"
            override fun apply() {
                text = now
            }

            override fun revert() {
                text = before
            }
        })
    }

    override val keyActions = listOf(KeyAction("bump", "Bump", "Adds one", CARD, listOf(KeyChord(KeyCodes.B, control = true))) { put("${this.text}+") })

    override fun commands() = listOf(MenuItem("Back of the card") { context.show(Back(this)) })

    override fun snapshot(): DocumentSnapshot {
        val taken = text
        return TextSnapshot(taken) { to ->
            file = to
            untitled = false
            saved = taken
        }
    }

    suspend fun save() {
        context.files.write(file, text.encodeToByteArray())
        saved = text
    }

    @Composable
    override fun Content(modifier: Modifier) {
        Column(modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp)) {
            Label("Card: $text")
            Box(Modifier.width(300.dp)) { TextInput(text, { put(it) }, live = true) }
            Button("Back") { context.show(Back(this@Card)) }
            Red()
        }
    }
}

/** The back of [card], of the same file, which it saves by itself. */
private class Back(private val card: Card) : EditorDocument {
    override val file get() = card.file
    override val title = "Back"
    override val dirty get() = card.dirty
    override val undo get() = card.undo
    override suspend fun saveAndWait(): SaveOutcome = SaveOutcome.Saved.also { card.save() }

    @Composable
    override fun Content(modifier: Modifier) = Box(modifier.fillMaxSize().padding(24.dp)) { Label("Back of ${card.title}") }
}

/** A square the program draws itself, behind the interface. */
@Composable
private fun Red() {
    val behind = behindInterface()
    val square = remember {
        (document.createElement("div") as HTMLElement).also {
            it.id = "red"
            it.style.cssText = "position:absolute;z-index:-1;pointer-events:none;background:#c03020"
        }
    }
    DisposableEffect(behind) {
        behind.prepend(square)
        onDispose { square.remove() }
    }
    val density = windowDensity().density
    Box(
        Modifier.size(120.dp, 60.dp).onGloballyPositioned {
            val at = it.positionInWindow()
            square.style.left = "${at.x / density}px"
            square.style.top = "${at.y / density}px"
            square.style.width = "${it.size.width / density}px"
            square.style.height = "${it.size.height / density}px"
        }.drawBehind { drawRect(Color.Transparent, blendMode = BlendMode.Clear) },
    )
}

internal fun asksFor(what: String): Boolean = js("new URLSearchParams(location.search).has(what)")

internal fun isGuest(): Boolean = js("!!globalThis.dittoGuestOffer")

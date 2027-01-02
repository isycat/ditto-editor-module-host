package com.isycat.editormodule.frame

import androidx.compose.runtime.getValue
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import com.isycat.editormodule.CarryTarget
import com.isycat.editormodule.host.WindowCarry
import toolkit.ui.WindowControls
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.EditorDocument
import toolkit.ui.Theme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.isycat.editormodule.host.routesKeys
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments

/**
 * A program's window below its title bar, as every program on the host has it: the tab bar, which on Windows is the
 * title bar too ([controls] given once the window's caption came off), with the program's menu behind the hamburger, a tab for each
 * document open and its unsaved mark, quick search and the front document's undo and redo; below it the document in
 * front, or the program's start; and over that, one notice at a time.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HostScreen(
    state: HostDocuments,
    program: EditorProgram,
    controls: WindowControls?,
    onSearch: () -> Unit,
    /** The window beside the main one this is, holding tabs dragged out to it; null for the main one. */
    torn: toolkit.ui.TabWindow<EditorDocument>? = null,
    /** Each key before what has the keyboard takes it: true where it was taken. */
    onPreviewKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { false },
    /** The window's keys, where they come through Compose alone (a page, a native window); null where the system's own hook routes them. */
    keys: com.isycat.editormodule.host.InputRouter? = null,
    /** The offer to open the program's files when they are double-clicked, which the main window shows as its notice; none where it is never made. */
    fileTypes: toolkit.appshell.FileTypesOffer? = null,
    /** Whether a tab pulled off the bar goes to another of the program's windows or one of its own; a program of one window keeps its tabs on its bar. */
    tearsOff: Boolean = true,
) {
    // As the design writes keys, in every window of a program with this frame.
    remember { toolkit.appshell.keys.MacKeySigns.shown = true }
    val settings = state.settings
    val keymap = settings.keymap
    val front = state.frontOf(torn)
    // What is carried over the window from other programs goes to what shows, where that takes it; files dropped otherwise
    // open as Open opens them: the program's own files and those it brings in, the rest passed over.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val carry = LocalWindowCarry.current ?: remember(state, program, torn) { WindowCarry(state, program, scope, torn) }
    // The same as long as the carry is: a new one in the middle of it would end it.
    val carries = remember(carry) { Modifier.filesCarried(carry) { !carry.targeted } }
    HostEffects(state, program, front, torn)
    val keysBefore = remember { KeysBeforePress() }
    val sides = remember(state, torn) { WindowSides(state, program, torn) }
    sides.touch = com.isycat.compose.ditto.Ditto.touch
    // What is carried in from another program goes to the side it is over, which comes into use.
    androidx.compose.runtime.SideEffect { carry.sideAt = sides::at }
    val areas = rememberAreas(state, torn)
    Column(
        Modifier.fillMaxSize().background(Theme.colors.window).then(carries)
            .onPreviewKeyEvent(onPreviewKey)
            // Nor does what has the keyboard hear a key while the program still opens what the window shows: Enter would
            // press a button of its start. The system's own key that closes the window (Alt+F4) goes on to it.
            .onPreviewKeyEvent { event -> !state.takesInput && !(event.isAltPressed && event.key == Key.F4) }
            .sideButtons { back -> state.takesInput && (program.sideButton(state, back) || state.step(back)) }
            // A press anywhere but in the document in front takes the editing keys from it.
            .pressesGiveKeys(state, toFront = false, keysBefore)
            // Routed through Compose, the keys are the screen's own while nothing in it has the keyboard.
            .onFocusChanged { areas.somewhere = it.hasFocus && !(keys != null && it.isFocused) }
            .let { if (keys != null) it.routesKeys(keys) else it },
    ) {
        // The bar and the notices leave the editing keys where a press on them found them.
        androidx.compose.runtime.CompositionLocalProvider(LocalKeysBeforePress provides keysBefore, LocalAreas provides areas, LocalWindowSides provides sides, LocalCarryHere provides carry) {
            if (state is com.isycat.editormodule.host.GuestDocuments) return@CompositionLocalProvider GuestBody(state, program, front)
            Box(Modifier.windowArea(WindowArea.TITLE).hearsKeysHeld(sides), propagateMinConstraints = true) { HostTitleBar(state, program, controls, torn, tearsOff, carry, onSearch) }
            HostBody(state, program, front, torn, fileTypes)
            if (com.isycat.compose.ditto.Ditto.touch) HostBottomBar(state, program, torn)
        }
    }
}

/**
 * What a guest in another program's window shows there ([com.isycat.editormodule.host.GuestDocuments]): its document in
 * front, or the page of its settings, with no bar of its own. What the program keeps in its bar runs there, unseen.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.GuestBody(state: com.isycat.editormodule.host.GuestDocuments, program: EditorProgram, front: EditorDocument?) {
    Box(Modifier.weight(1f)) {
        androidx.compose.foundation.layout.Row(Modifier.requiredSize(0.dp).clipToBounds().clearAndSetSemantics {}) { program.barStart(this, state) }
        Column(Modifier.fillMaxSize()) { HostBody(state, program, front, torn = null) }
        state.page?.let { page -> Box(Modifier.fillMaxSize().background(Theme.colors.window)) { page.Body(Modifier.fillMaxSize()) } }
    }
}

/** What a page hears carried over all of itself, not the window's content; null in a window, which hears it by itself ([filesCarried]). */
internal val LocalWindowCarry = androidx.compose.runtime.staticCompositionLocalOf<WindowCarry?> { null }

/** What is carried over the window its content is in, from other programs or by a document of its own; null outside a window's screen. */
internal val LocalCarryHere = androidx.compose.runtime.staticCompositionLocalOf<WindowCarry?> { null }

/**
 * Files, directories and text carried over the window from other programs, told to [target] with their place. The
 * system draws its own picture of them over the window where [pictured] says so, on a system that leaves that to the
 * window. Each system's window hands them over its own way.
 */
internal expect fun Modifier.filesCarried(target: CarryTarget, pictured: () -> Boolean = { true }): Modifier

/**
 * The mouse's back and forward buttons pressed anywhere in what this modifies that nothing under the pointer took, as
 * over the tab bar: told to [pressed], which takes the press where it did something.
 */
internal fun Modifier.sideButtons(pressed: (back: Boolean) -> Boolean): Modifier = composed {
    // The latest of what the buttons do, whatever the window recomposes with.
    val now by androidx.compose.runtime.rememberUpdatedState(pressed)
    sideButtonsOf { back -> now(back) }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun Modifier.sideButtonsOf(pressed: (back: Boolean) -> Boolean): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
            if (event.type != androidx.compose.ui.input.pointer.PointerEventType.Press) continue
            val back = when (event.button) {
                androidx.compose.ui.input.pointer.PointerButton.Back -> true
                androidx.compose.ui.input.pointer.PointerButton.Forward -> false
                else -> continue
            }
            val change = event.changes.firstOrNull() ?: continue
            if (!change.isConsumed && pressed(back)) change.consume()
        }
    }
}

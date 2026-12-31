package com.isycat.editormodule.frame

import com.isycat.editormodule.host.EditorProgram
import toolkit.files.Preferences

/** The offer of [program]'s desktop app; null where it has none ([EditorProgram.updates]), or where the page runs on nothing it is made for. */
internal fun desktopAppOffer(program: EditorProgram): DesktopAppOffer? {
    val updates = program.updates ?: return null
    val system = desktopSystem() ?: return null
    return DesktopAppOffer(updates, system, Preferences.ofProgram(program.id)) { kotlin.time.Clock.System.now().toEpochMilliseconds() }
}

/**
 * The desktop system the page's browser runs on; null on a phone, a tablet (an iPad says it is a Mac, but has touch) or a
 * Chromebook, and in a page shown within another, as a preview of the program.
 */
private fun desktopSystem(): String? = js(
    """{
    if (window.top !== window.self) return null;
    const agent = navigator.userAgent;
    if (/Android|iPhone|iPad|iPod|CrOS|Mobile/.test(agent)) return null;
    if (/Windows/.test(agent)) return 'Windows';
    if (/Macintosh/.test(agent)) return navigator.maxTouchPoints > 1 ? null : 'macOS';
    return /Linux/.test(agent) ? 'Linux' : null;
}""",
)

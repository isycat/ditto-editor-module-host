package com.isycat.editormodule.frame

import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.appshell.keys.KeyChord

/**
 * Whether a single-window host layer overlay (Quick Search, Preferences, menu, dialog) currently covers embedded surfaces:
 * read as state by the surfaces alone, the same function throughout, so that nothing else is composed as one opens.
 */
internal val LocalEmbeddedObscured = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Returns OS keyboard focus to the host window (e.g. after an embedded child surface hides, closes, or triggers a host command). */
internal val LocalHostFocus = staticCompositionLocalOf<() -> Unit> { {} }

/** Routes a key chord forwarded from an embedded surface through the host's [com.isycat.editormodule.host.InputRouter]: the same function throughout, as [LocalEmbeddedObscured]. */
internal val LocalEmbeddedKeyHandler = staticCompositionLocalOf<(KeyChord, preview: Boolean) -> Unit> { { _, _ -> } }

package com.isycat.editormodule.frame

import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.appshell.keys.KeyChord

/** Whether a single-window host layer overlay (Quick Search, Preferences, menu, dialog) currently covers embedded surfaces. */
internal val LocalEmbeddedObscured = staticCompositionLocalOf { false }

/** Returns OS keyboard focus to the host window (e.g. after an embedded child surface hides, closes, or triggers a host command). */
internal val LocalHostFocus = staticCompositionLocalOf<() -> Unit> { {} }

/** Routes a key chord forwarded from an embedded surface through the host's [com.isycat.editormodule.host.InputRouter]. */
internal val LocalEmbeddedKeyHandler = staticCompositionLocalOf<(KeyChord, preview: Boolean) -> Unit> { { _, _ -> } }

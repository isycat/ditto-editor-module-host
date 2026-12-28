package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable

/** compose-kmp's window tells its content of every key. */
@Composable
internal actual fun TellsModifierKeys(parent: () -> Long) {}

/** compose-kmp's window does, as Compose's own on the JVM. */
@Composable
internal actual fun ClosesPopupsOnEscape(parent: () -> Long) {}

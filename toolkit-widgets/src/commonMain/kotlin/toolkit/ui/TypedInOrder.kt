package toolkit.ui

import androidx.compose.runtime.Composable

/** [content], a window's, with what is typed fast in its text fields kept as it was typed: a browser page needs help with that, a desktop none. */
@Composable
internal expect fun TypedInOrder(content: @Composable () -> Unit)

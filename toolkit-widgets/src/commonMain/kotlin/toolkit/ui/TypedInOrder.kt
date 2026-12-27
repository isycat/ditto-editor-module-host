package toolkit.ui

import androidx.compose.runtime.Composable

/**
 * [content], a window's, with what is typed fast in its text fields kept as it was typed, and with Alt and a character
 * heard while text is typed: a browser page needs help with both, a desktop with neither.
 */
@Composable
internal expect fun TypedInOrder(content: @Composable () -> Unit)

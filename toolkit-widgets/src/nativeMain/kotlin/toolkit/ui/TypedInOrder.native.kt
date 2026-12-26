package toolkit.ui

import androidx.compose.runtime.Composable

@Composable
internal actual fun TypedInOrder(content: @Composable () -> Unit): Unit = content()

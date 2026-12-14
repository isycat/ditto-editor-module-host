package toolkit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration

/**
 * How long the system lets pass between the two clicks of a double click, in milliseconds, as the person set it (Windows'
 * double-click time, macOS's double-click interval, the JVM's awt.multiClickInterval); read each time, so a change in
 * the system's settings holds at once. Compose's own is a fixed 300 ms, which loses the double clicks of a person whose
 * system allows longer.
 */
internal expect fun systemDoubleClickMillis(): Long

/** [content] with every double click in it read against [systemDoubleClickMillis]. */
@Composable
internal fun SystemDoubleClickTime(content: @Composable () -> Unit) {
    val enclosing = LocalViewConfiguration.current
    val configuration = remember(enclosing) {
        object : ViewConfiguration by enclosing {
            override val doubleTapTimeoutMillis: Long get() = systemDoubleClickMillis()
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides configuration, content = content)
}

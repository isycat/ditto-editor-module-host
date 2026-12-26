package toolkit.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import toolkit.files.FilePath
import toolkit.text.loc
import toolkit.ui.Button
import toolkit.ui.Label
import toolkit.ui.Theme

/** Whether this program can draw a web page ([WebView]). */
expect val webViews: Boolean

/**
 * [text] as the web page [file] holds, as the person's browser would draw it. A new [text] shows as it is given, scrolled
 * where the page was.
 *
 * On the desktop the system's own web engine draws it (WebView2 on Windows, WKWebView on macOS, WebKitGTK on Linux), in a
 * process of its own, and what the page names beside itself (its pictures, styles and scripts) loads from [file]'s
 * directory, as a browser loads it. In a browser page the browser draws it, in a frame that reaches nothing of the
 * program's, and what the page's text and styles name is put into it from the program's files (`LocalPageFiles`), never
 * from outside the directory worked in.
 *
 * The page stays the page: a link out of it goes to [onLink], a menu or dialog of the engine's own never opens, and
 * nothing it stores is kept. It is a view as any other: what the interface draws above it shows above it.
 */
@Composable
fun WebView(file: FilePath, text: String, modifier: Modifier = Modifier, onLink: (String) -> Unit) = PageView(file, text, modifier, onLink)

@Composable
internal expect fun PageView(file: FilePath, text: String, modifier: Modifier, onLink: (String) -> Unit)

/** Says [why] no page shows, with what the system [said] of it where it did, and a button that shows it [again]. */
@Composable
internal fun Unshown(why: String, said: String, modifier: Modifier, again: () -> Unit) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(why, maxLines = 3)
        if (said.isNotEmpty()) Label(said, Modifier.padding(top = 4.dp), color = Theme.colors.textSecondary, maxLines = 3)
        Box(Modifier.padding(top = 12.dp)) { Button("Show it again".loc, onClick = again) }
    }
}

/** [file]'s address as a browser names it: `file:///D:/w/a%20page.html`. */
internal fun addressOf(file: FilePath): String = buildString {
    append("file://")
    // A Windows path's drive follows a slash.
    val path = if (file.text.startsWith("/")) file.text else "/" + file.text
    for (byte in path.encodeToByteArray()) {
        val c = byte.toInt().toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "/-._~!$&'()*+,;=:@") append(c)
        else append('%').append("0123456789ABCDEF"[(byte.toInt() shr 4) and 15]).append("0123456789ABCDEF"[byte.toInt() and 15])
    }
}

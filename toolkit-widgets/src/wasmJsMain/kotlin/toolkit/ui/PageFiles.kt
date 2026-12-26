package toolkit.ui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import toolkit.files.FilePath
import toolkit.files.FileStore

/**
 * The program's files, for a view that shows a web page out of them (toolkit-webview's `WebView`): what the page names
 * is read from [files], and nothing from outside [directory], the one worked in; where that is null, or the page's file
 * is not in it, nothing from outside the page's own directory.
 */
class PageFiles(val files: FileStore, val directory: () -> FilePath?)

/** The files of the program this composes in, as its frame gives them (`BrowserEditor`); null in a page without one, whose files are the origin's own. */
val LocalPageFiles: ProvidableCompositionLocal<PageFiles?> = staticCompositionLocalOf { null }

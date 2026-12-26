package toolkit.ui

import androidx.compose.ui.input.key.KeyEvent

/**
 * Whether AltGr was held: it types characters on many keyboards (`{` on a German one), so a chord bound to Ctrl+Alt
 * never takes them. AWT's `isAltGraphDown` on the JVM; on Linux and Windows the native window's own reading of it (X11's
 * level-3 modifier, Windows' right Alt with the Ctrl the system adds for it); in a page as the browser says; never on
 * macOS, which has no AltGr. AltGr's own press says so too, so it is never taken for Alt.
 */
expect val KeyEvent.isAltGraph: Boolean

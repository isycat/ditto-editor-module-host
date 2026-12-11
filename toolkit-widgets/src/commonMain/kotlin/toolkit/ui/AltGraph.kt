package toolkit.ui

import androidx.compose.ui.input.key.KeyEvent

/**
 * Whether AltGr was held: it types characters on many keyboards (`{` on a German one), so a chord bound to Ctrl+Alt
 * never takes them. AWT's `isAltGraphDown` on the JVM; on Linux and Windows the native window's own reading of it (X11's
 * level-3 modifier, Windows' right Alt with the Ctrl the system adds for it); never on macOS, which has no AltGr, nor in a
 * browser, whose page sees only the character typed.
 */
expect val KeyEvent.isAltGraph: Boolean

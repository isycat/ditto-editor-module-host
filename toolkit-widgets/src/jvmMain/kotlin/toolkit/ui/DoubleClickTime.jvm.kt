package toolkit.ui

// AWT's reading of the desktop's setting (Windows', GNOME's, macOS's), 500 ms where it knows none.
internal actual fun systemDoubleClickMillis(): Long =
    (java.awt.Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval") as? Int)?.takeIf { it > 0 }?.toLong() ?: 500L

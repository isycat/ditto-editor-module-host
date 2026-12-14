package toolkit.ui

// GTK's and Qt's default double-click time, which the desktops ship as theirs: the native Linux window reads no desktop
// setting for it yet.
internal actual fun systemDoubleClickMillis(): Long = 400L

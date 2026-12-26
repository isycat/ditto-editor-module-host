package com.isycat.editormodule.frame

import toolkit.appshell.keys.HoldWatch
import toolkit.ui.host.InputGrabs
import java.awt.EventQueue

/** AWT tells nothing of a keyboard or a click that X11's window manager takes. */
internal actual val holdWatch: HoldWatch? = if (!InputGrabs.known) null else HoldWatch { mousePressed, keyboardTaken ->
    InputGrabs.watch({ EventQueue.invokeLater(mousePressed) }) { EventQueue.invokeLater(keyboardTaken) }
}

package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostDialogs

/** [WindowDialogs], by the name it had while the system's own dialogs were asked: a program that gives this asks in its windows too. */
@Deprecated("Files are asked for in the program's own windows", ReplaceWith("WindowDialogs"))
object SystemDialogs : HostDialogs by WindowDialogs

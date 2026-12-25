package com.isycat.editormodule.host

/**
 * Whether the finalizer thread was started before `main`; null where nothing tried. In a file of its own, as reading it
 * must not be what runs the start (FinalizerThread.mingw.kt).
 */
internal object FinalizerThread {
    var started: Boolean? = null
}

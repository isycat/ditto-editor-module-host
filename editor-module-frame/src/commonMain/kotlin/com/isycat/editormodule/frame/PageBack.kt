package com.isycat.editormodule.frame

import androidx.compose.runtime.Composable

/**
 * While [enabled], a web page's Back, the browser's button or a phone's gesture, calls [onBack] and stays on the page. A
 * desktop's Back comes as a command ([com.isycat.editormodule.Command.BACK]), so there this is nothing.
 */
@Composable
internal expect fun PageBack(enabled: Boolean, onBack: () -> Unit)

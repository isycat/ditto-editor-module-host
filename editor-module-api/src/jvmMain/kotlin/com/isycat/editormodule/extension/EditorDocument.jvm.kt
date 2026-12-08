package com.isycat.editormodule.extension

internal actual fun codeEditorTaskbarGroup(): String? = toolkit.shell.AppUserModel.group("code-editor")

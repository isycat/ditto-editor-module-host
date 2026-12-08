package com.isycat.editormodule

import toolkit.files.FilePath

/** A place in source code: a file and a line in it, from 1. */
data class CodeLocation(val file: FilePath, val line: Int)

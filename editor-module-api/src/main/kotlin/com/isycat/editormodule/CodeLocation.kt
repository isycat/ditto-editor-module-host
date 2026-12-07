package com.isycat.editormodule

import java.nio.file.Path

/** A place in source code: a file and a line in it, from 1. */
data class CodeLocation(val file: Path, val line: Int)

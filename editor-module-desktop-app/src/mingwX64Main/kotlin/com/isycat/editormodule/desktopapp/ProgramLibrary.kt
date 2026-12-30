@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.isycat.editormodule.desktopapp

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.get
import kotlinx.cinterop.toKString

/** The program as Windows' single-file launcher runs it, in its own process (toolkit-single-native, program.h). */
@CName("toolkit_program_main")
fun programMain(count: Int, arguments: CPointer<CPointerVar<ByteVar>>?): Int {
    main(Array(count) { arguments?.get(it)?.toKString().orEmpty() })
    return 0
}

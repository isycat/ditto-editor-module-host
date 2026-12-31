@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package com.isycat.editormodule.bridge

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlin.native.CName

private val endpoint = NativeEndpoint(CountingCodec, object : Counting {
    override suspend fun words(text: String) = text.split(' ').filter(String::isNotEmpty)
    override suspend fun fail(message: String): Int = error(message)
    override suspend fun hold(): Int = error("unused")
    override suspend fun cancelled(count: Int) = count
    override suspend fun held(count: Int) = count
    override suspend fun window() = "native"

    override suspend fun classPath() = emptyList<String>()

    override suspend fun loads() = true

    override suspend fun draw() = error("unused")
    override suspend fun startApart(command: List<String>) = false
})

@CName("editor_bridge_test")
fun bridgeTest(data: CPointer<ByteVar>, size: Int, reply: CPointer<CFunction<(CPointer<ByteVar>, Int) -> Unit>>) =
    endpoint.call(data, size, reply)

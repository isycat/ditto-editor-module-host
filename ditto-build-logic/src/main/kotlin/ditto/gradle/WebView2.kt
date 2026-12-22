package ditto.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * Takes what a program needs of the pinned WebView2 SDK (Microsoft's package of it, by SHA-256): its header into
 * [headers], and into [output], in the layout of a jar's native programs, the loader it carries beside itself
 * (`<resourcePath>/windows-x86_64/WebView2Loader.dll`), which finds the web engine Windows has, and the SDK's licence.
 */
@CacheableTask
abstract class WebView2Sdk : DefaultTask() {
    @get:Input
    val version: String = VERSION

    @get:Input
    abstract val resourcePath: Property<String>

    @get:OutputDirectory
    abstract val headers: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Internal
    abstract val gradleUserHome: DirectoryProperty

    @TaskAction
    fun take() {
        val sdk = home(gradleUserHome.get().asFile)
        val headers = headers.get().asFile.apply { deleteRecursively() }
        val output = output.get().asFile.apply { deleteRecursively() }
        File(sdk, "build/native/include/WebView2.h").copyTo(File(headers, "WebView2.h"))
        File(sdk, "build/native/x64/WebView2Loader.dll").copyTo(File(output, "${resourcePath.get()}/windows-x86_64/WebView2Loader.dll"))
        File(sdk, "LICENSE.txt").copyTo(File(output, "META-INF/WebView2Loader-LICENSE.txt"))
    }

    companion object {
        const val VERSION = "1.0.4402.50"
        private const val SHA_256 = "ce932a5fc2e49a050839434eec3d31f8ff0b7cb8e2ffcc79cb541b256f4b1f2b"

        /** The SDK's directory, installing it under [gradleUserHome] if needed; safe across concurrent builds and tasks. */
        @Synchronized
        fun home(gradleUserHome: File): File {
            val root = File(gradleUserHome, "caches/ditto/webview2").apply { mkdirs() }
            val home = File(root, VERSION)
            val licence = File(home, "LICENSE.txt")
            if (licence.isFile) return home
            FileChannel.open(File(root, ".lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                channel.lock().use {
                    val url = "https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$VERSION/microsoft.web.webview2.$VERSION.nupkg"
                    if (!licence.isFile) PinnedArchive.install("WebView2 SDK", url, SHA_256, home)
                }
            }
            return home
        }
    }
}

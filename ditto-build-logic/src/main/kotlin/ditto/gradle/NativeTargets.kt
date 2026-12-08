package ditto.gradle

import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * The Kotlin/Native targets of every module game code uses, so a project set to the native runtime builds the same game
 * code for them (docs/native-runtime.md): Windows x64, Linux x64 and macOS on Apple silicon, as moonshine runs on all
 * three systems alike (AGENTS.md, "Platforms"). Not Intel Macs: Compose's runtime, which the interface is built on,
 * publishes no library for them.
 *
 * The default development build compiles none of them: everyBuildTests and the editor's install run on the JVM. The heavy
 * suite compiles every module's native library (`nativeLibraries`).
 */
object NativeTargets {
    /** The targets' names, as Kotlin/Native and the project's export name them. */
    val NAMES = listOf("mingwX64", "linuxX64", "macosArm64")

    /**
     * Android's, which an Android game is built for: phones and tablets, and an emulator on a PC. Their libraries build
     * from any machine against the NDK's sysroot ([AndroidNdk]). The Kotlin/Native targets are added by [addAndroid], only
     * to a build that asks for them (`-Pmoonshine.android=true`) while the Android game host is brought up.
     */
    val ANDROID = listOf("androidNativeArm64", "androidNativeX64")

    /** Whether this build compiles Kotlin for Android ([ANDROID]): the `moonshine.android` property set to true. */
    fun android(project: org.gradle.api.Project): Boolean = project.providers.gradleProperty("moonshine.android").orNull == "true"

    /** Each target's name as the Kotlin/Native compiler's `-target` option and its libraries name it. */
    val COMPILER_NAMES = mapOf("mingwX64" to "mingw_x64", "linuxX64" to "linux_x64", "macosArm64" to "macos_arm64")

    /** Each [ANDROID] target's name as the compiler's `-target` option and its libraries name it. */
    val ANDROID_COMPILER_NAMES = mapOf("androidNativeArm64" to "android_arm64", "androidNativeX64" to "android_x64")

    /** The desktop target of the machine building, as [COMPILER_NAMES] names it. */
    val HOST: String = with(System.getProperty("os.name")) {
        when {
            startsWith("Windows") -> "mingwX64"
            startsWith("Mac") -> "macosArm64"
            else -> "linuxX64"
        }
    }

    /**
     * The targets native games' libraries are gathered for, by their compiler names: this machine's desktop alone, as an
     * install builds them, since each other takes minutes; every desktop where `moonshine.native.targets` is `all`, as
     * the daily suite and the cloud ask; and Android's where the build compiles for it ([android]).
     */
    /** Whether the build makes native code for every desktop, `moonshine.native.targets=all`, rather than this machine's alone. */
    fun allDesktops(project: org.gradle.api.Project): Boolean = project.providers.gradleProperty("moonshine.native.targets").orNull == "all"

    fun gameTargets(project: org.gradle.api.Project): Map<String, String> {
        val desktops = if (allDesktops(project)) {
            COMPILER_NAMES
        } else {
            COMPILER_NAMES.filterKeys { it == HOST }
        }
        return if (android(project)) desktops + ANDROID_COMPILER_NAMES else desktops
    }

    fun add(kotlin: KotlinMultiplatformExtension) {
        kotlin.mingwX64()
        kotlin.linuxX64()
        kotlin.macosArm64()
    }

    /** The [ANDROID] targets, where the build asks for them ([android]). */
    fun addAndroid(kotlin: KotlinMultiplatformExtension, project: org.gradle.api.Project) {
        if (!android(project)) return
        kotlin.androidNativeArm64()
        kotlin.androidNativeX64()
    }
}

// The editor module host's standard look (docs/editor-module-api.md, IDE-41): the program's windows (runEditor), its
// title bar with the menu, tabs and undo buttons, the docks drawn, Preferences and the keyboard shortcuts' windows, and
// the console and history panels. A program on the host's core that draws these its own way leaves it out. dittoCAD's
// app and the standalone IDE run on it; another program's editor may take its parts.
import ditto.gradle.opensWindows

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

// The docks, the console and history panels and the window's body are common code; the desktop's windows are the
// JVM's, a browser page's frame its own (docs/multiplatform.md, landing 6), a native program's Compose's own window
// (docs/editor-module-native.md).
kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-native's (ditto.gradle.ComposeNativeVariants).
    macosArm64()
    linuxX64 {
        compilations.getByName("main").cinterops {
            create("x11Capture") { definitionFile.set(file("src/nativeInterop/cinterop/x11Capture.def")) }
            create("x11Place") { definitionFile.set(file("src/nativeInterop/cinterop/x11Place.def")) }
            create("systemEnd") { definitionFile.set(file("src/nativeInterop/cinterop/systemEnd.def")) }
            create("x11Pointer") { definitionFile.set(file("src/nativeInterop/cinterop/x11Pointer.def")) }
        }
        compilations.getByName("test").cinterops {
            create("x11Keys") { definitionFile.set(file("src/linuxX64Test/cinterop/x11Keys.def")) }
            create("x11Mouse") { definitionFile.set(file("src/linuxX64Test/cinterop/x11Mouse.def")) }
        }
    }
    mingwX64()
    // The desktop's programs, the JVM's and the native ones: their tests draw the window to compare its pictures.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("desktopNative") {
                    withMacosArm64()
                    // Linux and Windows on compose-native's window, one code for both.
                    group("composeNative") {
                        withLinuxX64()
                        withMingwX64()
                    }
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":editor-module-host"))
        }
        // The system's own file dialogs, which a desktop program's documents are opened and saved through, and the picker a
        // window draws of its own, which a native program gives its window (runWindow's files).
        getByName("desktopMain").dependencies {
            api(project(":toolkit-dialogs"))
        }
        // The native programs' own window loops pace their frames by the host's scheduler.
        getByName("desktopNativeMain").dependencies {
            implementation(project(":toolkit-frames"))
            // The launcher's splash, put away once the window has drawn (toolkit.shell.LauncherSplash).
            implementation(project(":toolkit-shell"))
            // What a system tells of the mouse on a thread of its own, summed for the main one (SystemPointer).
            implementation(libs.atomicfu)
        }
        // A native program's crashes: reported in its product's directory and said in its log (RunCrashes). Linux and
        // Windows only: toolkit-crash's macOS library builds only on a Mac, and this module's macOS one is built off it.
        getByName("composeNativeMain").dependencies {
            implementation(project(":toolkit-crash"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            // A module to run on it.
            implementation(project(":editor-module-sample"))
        }
        wasmJsTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            implementation(libs.jna.platform)
            implementation(libs.kotlinx.coroutines.swing)
        }
        jvmTest.dependencies {
            // Its window's screen drawn headless, as the person sees it.
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.coroutines.test)
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())

tasks.named<Test>("integrationTest") {
    val desktop = when {
        System.getProperty("os.name").startsWith("Windows") -> listOf("sun.awt.windows")
        // The embedded frame's package, and those the test reads its parent's view through.
        System.getProperty("os.name").startsWith("Mac") -> listOf("sun.lwawt.macosx", "sun.lwawt", "sun.awt")
        else -> listOf("sun.awt.X11")
    }
    for (name in desktop) jvmArgs("--add-exports=java.desktop/$name=ALL-UNNAMED")
}

// Each desktop target's test draws the window (HostScreenPictureTest) into the build's pictures; nativePicture checks
// that the native program's are the JVM's pixel for pixel, on the system the build runs on.
val pictures = layout.buildDirectory.dir("pictures").get().asFile
val symbols = rootProject.file("toolkit-widgets/src/commonMain/resources/fonts/toolkit-symbols.ttf")
val dittoFonts = ditto.gradle.DittoFonts.files(project, libs.ditto.parts)
tasks.withType<Test>().configureEach { environment("FRAME_PICTURES", pictures) }
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    environment("FRAME_PICTURES", pictures.path)
    environment("TOOLKIT_SYMBOLS", symbols.path)
    dependsOn(dittoFonts)
    environment("DITTO_FONTS", dittoFonts.get().destinationDir.path)
    // Its window on the build's private display (AltGraphWindowTest).
    opensWindows()
}

tasks.register("nativePicture") {
    description = "Checks that the native program draws the window as the JVM's does, pixel for pixel."
    val os = System.getProperty("os.name")
    // Of a system's tests in two parts (the root's ditto.part), one draws both pictures on Windows, none on macOS, whose
    // are compared in a job of their own.
    val part = providers.gradleProperty("ditto.part").orNull
    onlyIf("both programs are drawn") { part == null || (part == "native" && os.startsWith("Windows")) }
    dependsOn("jvmTest", if (os.startsWith("Mac")) "macosArm64Test" else if (os.startsWith("Windows")) "mingwX64Test" else "linuxX64Test")
    // The files themselves, not the script's values, kept with the task for the configuration cache.
    val jvmPicture = pictures.resolve("host-screen-jvm.rgba")
    val nativePicture = pictures.resolve("host-screen-native.rgba")
    doLast {
        val jvm = jvmPicture.readBytes()
        val native = nativePicture.readBytes()
        val differing = if (jvm.size != native.size) -1 else jvm.indices.count { jvm[it] != native[it] }
        if (differing != 0) throw GradleException("The native window's picture differs from the JVM's: ${if (differing < 0) "sizes" else "$differing bytes"} (build/pictures)")
        logger.lifecycle("The native window draws as the JVM's: ${jvm.size / 4} pixels the same")
    }
}

tasks.named("check") { dependsOn("nativePicture") }

// compose-native publishes each native desktop's library alone: Compose's common metadata stays JetBrains', which has no
// Linux or Windows window. So the code shared by Linux and Windows on compose-native's window (composeNativeMain)
// compiles into each system's library, as compose-native's own shared code does, never as metadata of its own.
tasks.matching { it.name == "compileComposeNativeMainKotlinMetadata" }.configureEach { enabled = false }

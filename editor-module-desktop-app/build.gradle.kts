// A minimal desktop program on the host: the standard look running the notes module (editor-module-sample), as the JVM
// program and as the native macOS one, the same program both ways. CI starts each and compares how soon its window
// draws (docs/editor-module-native.md). It is not published.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-native's (ditto.gradle.ComposeNativeVariants).
    for (target in listOf(macosArm64(), linuxX64(), mingwX64())) target.binaries.executable {
        entryPoint = "com.isycat.editormodule.desktopapp.main"
        baseName = "notes"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":editor-module-frame"))
            implementation(project(":editor-module-sample"))
        }
        jvmMain.dependencies {
            // Skia for each desktop the JVM program runs on.
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

// The native program reads Toolkit Symbols from beside itself (and on Windows, Skia's DLL: ditto.gradle.SkiaWindowsRuntime).
val symbols = rootProject.file("toolkit-widgets/src/commonMain/resources/fonts/toolkit-symbols.ttf")
kotlin.targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
    binaries.withType<org.jetbrains.kotlin.gradle.plugin.mpp.Executable>().configureEach {
        val executable = this
        linkTaskProvider.configure {
            // The files themselves, not the script's values, kept with the task for the configuration cache.
            val directory = executable.outputDirectory
            val font = symbols
            doLast {
                font.copyTo(directory.resolve("fonts/toolkit-symbols.ttf"), overwrite = true)
            }
        }
    }
}

// The JVM program run from the build, as `<program> args`: `./gradlew :editor-module-desktop-app:runJvm --args=--timed`.
tasks.register<JavaExec>("runJvm") {
    description = "Runs the notes program on the JVM."
    val jvm = kotlin.jvm().compilations.getByName("main")
    classpath(jvm.output.allOutputs, jvm.runtimeDependencyFiles)
    mainClass.set("com.isycat.editormodule.desktopapp.MainKt")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    // A program with windows: AWT is not headless, whatever the machine running the build guesses.
    jvmArgs("-Djava.awt.headless=false")
}

// The Linux program links on Linux: linked on Windows, skiko's Linux bridges lose Skia's symbols (undefined
// SkCanvas and SkNWayCanvas members, CI 12-09). Linux's CI job links and runs it.
if (System.getProperty("os.name").startsWith("Windows")) {
    tasks.matching { it.name.startsWith("link") && it.name.endsWith("ExecutableLinuxX64") }.configureEach { enabled = false }
}

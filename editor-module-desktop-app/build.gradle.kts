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
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-kmp's.
    for (target in listOf(macosArm64(), linuxX64(), mingwX64())) target.binaries.executable {
        entryPoint = "com.isycat.editormodule.desktopapp.main"
        baseName = "notes"
        // No console window beside it on Windows.
        ditto.gradle.WindowedProgram.apply(this)
    }
    // Windows' single-file launcher runs the program as a library in its own process (ProgramLibrary.kt, docs/updates.md).
    mingwX64().binaries.sharedLib(listOf(org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG)) { baseName = "notes" }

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

// The native program reads its fonts from beside itself (and on Windows, Skia's DLL: ditto.gradle.SkiaWindowsRuntime).
val symbols = rootProject.file("toolkit-widgets/src/commonMain/resources/fonts/toolkit-symbols.ttf")
val dittoFonts = ditto.gradle.DittoFonts.files(project, libs.ditto.parts)
kotlin.targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
    binaries.matching { it is org.jetbrains.kotlin.gradle.plugin.mpp.Executable || it is org.jetbrains.kotlin.gradle.plugin.mpp.SharedLibrary }.configureEach {
        val program = this
        linkTaskProvider.configure {
            // The files themselves, not the script's values, kept with the task for the configuration cache.
            val directory = program.outputDirectory
            val font = symbols
            val ditto = files(dittoFonts)
            inputs.files(ditto)
            doLast {
                font.copyTo(directory.resolve("fonts/toolkit-symbols.ttf"), overwrite = true)
                for (from in ditto) from.copyRecursively(directory, overwrite = true)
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
}

// What .github/scripts/updates.py makes a packaged notes program of: the JVM program's jars, and the tool that packs and signs it.
val packagingTool by configurations.creating
dependencies { packagingTool(project(":toolkit-package")) }
tasks.register("notesJars") {
    description = "Gathers the JVM notes program's jars."
    val jars = files(tasks.named("jvmJar"), kotlin.jvm().compilations.getByName("main").runtimeDependencyFiles)
    val into = layout.buildDirectory.dir("updates/jars")
    inputs.files(jars)
    outputs.dir(into)
    doLast {
        val directory = into.get().asFile
        directory.deleteRecursively()
        // Two groups publish jars of one name (Compose's runtime): each has its place in the class path before it.
        jars.files.filter { it.isFile }.forEachIndexed { at, jar -> jar.copyTo(directory.resolve("${at.toString().padStart(3, '0')}-${jar.name}")) }
    }
}
tasks.register<Sync>("packagingToolJars") {
    description = "Gathers the packaging tool's jars."
    from(packagingTool)
    into(layout.buildDirectory.dir("updates/tool"))
}

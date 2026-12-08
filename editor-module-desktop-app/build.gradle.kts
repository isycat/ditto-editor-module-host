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
    // Compose's UI is published for macOS alone among native desktops (docs/editor-module-native.md, step 1).
    macosArm64 {
        binaries.executable {
            entryPoint = "com.isycat.editormodule.desktopapp.main"
            baseName = "notes"
        }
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

// The native program reads Toolkit Symbols from beside itself.
val symbols = rootProject.file("toolkit-widgets/src/commonMain/resources/fonts/toolkit-symbols.ttf")
kotlin.macosArm64().binaries.withType<org.jetbrains.kotlin.gradle.plugin.mpp.Executable>().configureEach {
    val executable = this
    linkTaskProvider.configure {
        val directory = executable.outputDirectory
        doLast {
            symbols.copyTo(directory.resolve("fonts/toolkit-symbols.ttf"), overwrite = true)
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

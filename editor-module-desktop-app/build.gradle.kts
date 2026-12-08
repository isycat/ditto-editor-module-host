// A minimal desktop program on the host: the standard look running the notes module (editor-module-sample), as dittoCAD's
// program runs its modules. It is not published.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()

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

// The JVM program run from the build, as `<program> args`: `./gradlew :editor-module-desktop-app:runJvm --args=--timed`.
tasks.register<JavaExec>("runJvm") {
    description = "Runs the notes program on the JVM."
    val jvm = kotlin.jvm().compilations.getByName("main")
    classpath(jvm.output.allOutputs, jvm.runtimeDependencyFiles)
    mainClass.set("com.isycat.editormodule.desktopapp.MainKt")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

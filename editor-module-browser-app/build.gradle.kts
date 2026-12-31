// A minimal program on the host in a browser page: the standard look's browser frame running the notes module
// (editor-module-sample), as a page of dittoCAD's would run its modules. It shows that the host, the frame and a module
// run in a browser, and CI takes its picture. It is not published.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig { outputFileName = "editor-module-browser-app.js" }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain.dependencies {
            implementation(project(":editor-module-frame"))
            implementation(project(":editor-module-sample"))
        }
    }
}

// The interface's fonts beside the page, as every program's page build lays them.
evaluationDependsOn(":toolkit-widgets")
val pageFonts = project(":toolkit-widgets").tasks.named<Jar>("page")
tasks.named<ProcessResources>("wasmJsProcessResources") {
    from(pageFonts.map { zipTree(it.archiveFile) }) { exclude("META-INF/**") }
}

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())

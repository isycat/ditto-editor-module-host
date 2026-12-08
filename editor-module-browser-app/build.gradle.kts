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

ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())

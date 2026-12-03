// What a program shows people, in their language (docs/ux-standards.md, N6; backlog UX-36): tr() and its plurals and
// arguments, the languages' catalogs (gettext's PO, which each program ships as toolkit/text/<language>.po) and the
// pseudolocale. Common code on every target, so a program's windows, its modules and its games share one current language.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    moonshine.gradle.NativeTargets.add(this)
    moonshine.gradle.NativeTargets.addAndroid(this, project)

    sourceSets {
        commonMain.dependencies {
            // The current language is snapshot state: what reads it in composition redraws when it changes.
            api(libs.compose.runtime)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

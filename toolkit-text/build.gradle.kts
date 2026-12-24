// What a program shows people, in their language (docs/ux-standards.md, N6; backlog UX-36): .loc and its plurals and
// arguments, the languages' catalogs (Project Fluent's .ftl through fluent-kotlin, which each program ships as
// toolkit/text/<language>.ftl) and the pseudolocale. Common code on every target, so a program's windows, its modules and its games share one current language.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    macosArm64()
    linuxX64()
    mingwX64()
    ditto.gradle.NativeTargets.add(this)
    ditto.gradle.NativeTargets.addAndroid(this, project)

    sourceSets {
        commonMain.dependencies {
            // The current language is snapshot state: what reads it in composition redraws when it changes.
            api(libs.compose.runtime)
            // The catalogs' reader and formatter, with CLDR's plural rules.
            implementation(libs.fluent.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            // The runtime's own, 1.9.0, does not link in a browser test with this Kotlin.
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

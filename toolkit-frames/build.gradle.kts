// When the interface's frames run, on every platform (docs/frames.md): the frame scheduler and its clocks, in common
// code with no window system, Compose or JVM in it. Each platform gives its interface thread and its screen's refreshes.
plugins {
    kotlin("multiplatform")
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

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

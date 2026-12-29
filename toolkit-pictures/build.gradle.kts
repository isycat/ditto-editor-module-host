// Pictures one graphics API draws for another on the same device to show (SharedPictures): the contract between a
// view's producer (an engine's Vulkan frames) and the interface showing them, on the JVM and natively alike.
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
    sourceSets.commonTest.dependencies { implementation(kotlin("test")) }
}

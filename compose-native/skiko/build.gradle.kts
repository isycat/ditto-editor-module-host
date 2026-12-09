// Skiko's Kotlin for Windows native (mingwX64), which JetBrains does not publish: its own sources at the release the host
// takes, built as its linuxX64 library is, calling its bridges and Skia in skiko-windows-x64.dll (skia-windows/).
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

apply(plugin = "org.jetbrains.kotlin.multiplatform")

val release = "v${libs.versions.skiko.get()}"
val sources = layout.buildDirectory.dir("skiko-sources")

val skikoSources by tasks.registering(Exec::class) {
    description = "Fetches skiko's sources at $release."
    inputs.property("release", release)
    outputs.dir(sources)
    val target = sources.get().asFile
    doFirst { target.deleteRecursively() }
    commandLine(
        "bash", "-c",
        "git -c advice.detachedHead=false clone -q --depth 1 --branch $release --filter=blob:none --sparse https://github.com/JetBrains/skiko.git '$target' && " +
            "git -C '$target' sparse-checkout set skiko/src/commonMain/kotlin skiko/src/nativeJsMain/kotlin skiko/src/nativeMain/kotlin",
    )
}

fun upstream(set: String) = sources.map { it.dir("skiko/src/$set/kotlin") }

configure<KotlinMultiplatformExtension> {
    mingwX64()
    // Skiko's own order: common, then what native and the web share, then native, then the system's.
    sourceSets {
        val nativeJsMain = create("nativeJsMain") { dependsOn(getByName("commonMain")); kotlin.srcDir(upstream("nativeJsMain")) }
        val nativeMain = create("skikoNativeMain") {
            dependsOn(nativeJsMain)
            kotlin.srcDir(upstream("nativeMain"))
            // Windows' own (src/mingwX64Main).
            kotlin.exclude("**/skiko/Resources.native.kt")
        }
        getByName("mingwX64Main").dependsOn(nativeMain)
        getByName("commonMain") {
            kotlin.srcDir(upstream("commonMain"))
            dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0") }
        }
        configureEach {
            languageSettings {
                optIn("kotlin.native.SymbolNameIsInternal")
                optIn("kotlinx.cinterop.ExperimentalForeignApi")
                optIn("org.jetbrains.skiko.InternalSkikoApi")
            }
        }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach { dependsOn(skikoSources) }

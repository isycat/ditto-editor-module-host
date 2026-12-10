// Skiko's Kotlin for Windows native (mingwX64), which JetBrains does not publish: its own sources at the release the host
// takes, built as its linuxX64 library is, calling its bridges and Skia in skiko-windows-x64.dll (skia-windows/).
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

apply(plugin = "org.jetbrains.kotlin.multiplatform")
apply(plugin = "maven-publish")

group = "com.isycat.compose"
// skiko's version, then this build's revision of it (ditto.gradle.ComposeNativeVariants.SKIKO_REVISION), raised with
// every change to what it publishes.
version = "${libs.versions.skiko.get()}-1"

/**
 * skiko's bridges and Skia as Windows' DLL, as skia-windows/build-bridges.sh makes it (on Windows CI): the directory
 * holding skiko-windows-x64.lib, its import library, which the Windows library carries for the programs it links into.
 */
val skiaWindows: String? = providers.gradleProperty("ditto.skia.windows").orNull
// Fetched by the root build (its skikoSources task).
val skikoSources = rootProject.tasks.named<DefaultTask>("skikoSources")
val sources = rootProject.layout.buildDirectory.dir("skiko-sources")

/** skiko's source set [set], made by [skikoSources]: whatever reads it (compiling, the sources jar) runs after it. */
fun upstream(set: String) = files(sources.map { it.dir("skiko/src/$set/kotlin") }).builtBy(skikoSources)

configure<KotlinMultiplatformExtension> {
    mingwX64 {
        if (skiaWindows != null) compilations.getByName("main").compileTaskProvider.configure {
            val library = file("$skiaWindows/skiko-windows-x64.lib")
            inputs.file(library)
            compilerOptions.freeCompilerArgs.addAll("-include-binary", library.path)
        }
    }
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
// Only the Windows library is this build's to make: the common metadata a program takes is skiko's own.
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("KotlinMetadata") }.configureEach { enabled = false }

// The DLL and ICU's data the Windows library calls, published beside it as its `runtime` zip, which each Windows program
// takes beside itself (ditto.gradle.SkiaWindowsRuntime).
val runtimeZip = tasks.register<Zip>("skiaWindowsRuntime") {
    description = "Packs Skia's Windows DLL and ICU's data for the programs."
    val directory = skiaWindows ?: return@register
    from(file("$directory/skiko-windows-x64.dll"), file("$directory/icudtl.dat"))
    archiveClassifier.set("runtime")
    destinationDirectory.set(layout.buildDirectory.dir("skia-windows-runtime"))
}

configure<PublishingExtension> {
    if (skiaWindows != null) publications.withType<MavenPublication>().matching { it.name == "mingwX64" }.configureEach {
        artifact(runtimeZip) { classifier = "runtime" }
    }
    repositories.maven {
        name = "isycat"
        url = uri("https://repo.isycat.com")
        credentials(HttpHeaderCredentials::class) {
            name = "Authorization"
            value = "Bearer " + System.getenv("ISYCAT_REPO_MASTER_TOKEN").orEmpty()
        }
        authentication { create<HttpHeaderAuthentication>("header") }
    }
}

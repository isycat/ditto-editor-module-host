import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

// Compose's sources at the release the host builds against, fetched once into the build: only the parts built here.
val composeVersion = libs.versions.compose.get()
val release = "v$composeVersion"
val sources = layout.buildDirectory.dir("compose-sources")

val composeSources by tasks.registering(Exec::class) {
    description = "Fetches Compose's sources at $release."
    inputs.property("release", release)
    outputs.dir(sources)
    val target = sources.get().asFile
    doFirst { target.deleteRecursively() }
    commandLine(
        "bash", "-c",
        "git clone -q --depth 1 --branch $release --filter=blob:none --sparse " +
            "https://github.com/JetBrains/compose-multiplatform-core.git '$target' && " +
            "git -C '$target' sparse-checkout set compose/ui compose/foundation compose/animation",
    )
}

/**
 * A module built here: where its sources are in Compose's tree, and what it takes, as its macOS publication names it;
 * AndroidX's own libraries by their AndroidX names, which publish the native desktops (JetBrains' redirects of
 * navigationevent and lifecycle name linuxX64 artifacts they never published).
 */
class Module(
    val upstream: String,
    val api: List<String> = emptyList(),
    val implementation: List<String> = emptyList(),
    /** The opt-ins Compose's own build gives the module's sources. */
    val optIns: List<String> = emptyList(),
    /**
     * macOS's own files (macosMain) that are plain Kotlin and say what the JVM desktop's say, word for word: the native
     * desktops take them as they are. Those that differ from the JVM desktop's are written here (desktopNativeMain).
     */
    val sharedFromMacos: List<String> = emptyList(),
)

val collection = "androidx.collection:collection:1.5.0"
val annotation = "androidx.annotation:annotation:1.9.1"
val runtime = "org.jetbrains.compose.runtime:runtime:$composeVersion"
val saveable = "org.jetbrains.compose.runtime:runtime-saveable:$composeVersion"
val collectionInternal = "org.jetbrains.compose.collection-internal:collection:1.10.0"
val annotationInternal = "org.jetbrains.compose.annotation-internal:annotation:1.10.0"
val atomicfu = "org.jetbrains.kotlinx:atomicfu:0.28.0"
val coroutines = "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0"
val skiko = "org.jetbrains.skiko:skiko:${libs.versions.skiko.get()}"

val modules = mapOf(
    "ui-util" to Module("compose/ui/ui-util", implementation = listOf(collection, runtime)),
    "ui-geometry" to Module("compose/ui/ui-geometry", api = listOf(annotation), implementation = listOf(runtime, ":ui-util")),
    "ui-unit" to Module(
        "compose/ui/ui-unit", api = listOf(annotation, ":ui-geometry"),
        implementation = listOf(collection, runtime, ":ui-util", annotationInternal, collectionInternal, atomicfu),
    ),
    "ui-graphics" to Module(
        "compose/ui/ui-graphics", api = listOf(annotation, ":ui-unit", skiko),
        implementation = listOf(collection, runtime, ":ui-util", collectionInternal),
    ),
    "ui-text" to Module(
        "compose/ui/ui-text", api = listOf(":ui-graphics", ":ui-unit", skiko),
        implementation = listOf(collection, runtime, saveable, ":ui-util", collectionInternal, atomicfu, coroutines),
        optIns = listOf("androidx.compose.ui.text.ExperimentalTextApi"),
    ),
    "ui-backhandler" to Module(
        "compose/ui/ui-backhandler", api = listOf(runtime, ":ui-util"),
        implementation = listOf("androidx.navigationevent:navigationevent-compose:1.1.0"),
    ),
    "ui" to Module(
        "compose/ui/ui",
        api = listOf(
            saveable, ":ui-geometry", ":ui-graphics", ":ui-text", ":ui-unit", ":ui-util", skiko,
            "androidx.compose.runtime:runtime-retain:1.12.1", "androidx.savedstate:savedstate-compose:1.4.0",
            "androidx.lifecycle:lifecycle-runtime-compose:2.11.0",
        ),
        implementation = listOf(
            annotation, collection, runtime, ":ui-backhandler", annotationInternal, collectionInternal, atomicfu, coroutines,
            "androidx.lifecycle:lifecycle-viewmodel:2.11.0",
            
            "androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0",
            "androidx.lifecycle:lifecycle-viewmodel-savedstate:2.11.0",
            "androidx.navigationevent:navigationevent-compose:1.1.0",
        ),
        optIns = listOf("androidx.compose.ui.ExperimentalComposeUiApi", "androidx.compose.ui.InternalComposeUiApi"),
    ),
    "animation-core" to Module(
        "compose/animation/animation-core", api = listOf(coroutines),
        implementation = listOf(collection, runtime, ":ui", ":ui-graphics", ":ui-unit", ":ui-util", collectionInternal, atomicfu),
    ),
    "foundation-layout" to Module(
        "compose/foundation/foundation-layout", api = listOf(":ui"),
        implementation = listOf(collection, runtime, ":ui-unit", ":ui-util", ":animation-core"),
    ),
    "animation" to Module(
        "compose/animation/animation", api = listOf(":animation-core", ":foundation-layout", runtime, ":ui-geometry"),
        implementation = listOf(collection, ":ui", ":ui-graphics", ":ui-util"),
    ),
    "foundation" to Module(
        "compose/foundation/foundation", api = listOf(":animation", runtime, ":ui", collection),
        implementation = listOf(":foundation-layout", ":ui-text", ":ui-util", atomicfu, skiko),
        optIns = listOf("androidx.compose.foundation.ExperimentalFoundationApi"),
        sharedFromMacos = listOf(
            "Clickable", "Overscroll", "RequestFocusOnClick", "LazyList", "CoreTextField", "TextFieldPointerModifier",
            "TouchMode", "TextFieldCoreModifier", "TextFieldKeyEventHandler", "TextFieldMagnifierNode", "SelectionController",
            "DefaultTextSelectionColors", "SelectionGestures", "SelectionHandles", "Scrollable", "TextFieldScroll", "ContextMenu", "SelectionManager",
            "TextFieldSelectionManager",
        ).map { "$it.macos.kt" },
    ),
)

subprojects {
    val module = modules[name] ?: return@subprojects
    apply(plugin = "org.jetbrains.kotlin.multiplatform")
    apply(plugin = "org.jetbrains.kotlin.plugin.compose")
    group = "com.isycat.compose"
    version = composeVersion
    val upstream = sources.map { it.dir("${module.upstream}/src") }
    val sharedFromMacos = tasks.register<Sync>("sharedFromMacos") {
        dependsOn(composeSources)
        from(upstream.map { it.dir("macosMain/kotlin") }) { include { it.isDirectory || it.name in module.sharedFromMacos } }
        includeEmptyDirs = false
        into(layout.buildDirectory.dir("shared-from-macos"))
    }
    configure<KotlinMultiplatformExtension> {
        linuxX64()
        // Compose's own source sets, in the order each sees the last, then the native desktops' own: what the JVM
        // desktop does in plain Kotlin, shared (desktopNative), and each system's.
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        applyHierarchyTemplate {
            common {
                group("nonAndroid") {
                    group("skiko") {
                        group("skikoExcludingWeb") {
                            group("nonJvm") {
                                group("native") {
                                    group("desktopNative") {
                                        group("linux") { withLinuxX64() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        sourceSets.configureEach {
            val set = name
            if (set.endsWith("Main") && set !in setOf("desktopNativeMain", "linuxMain", "linuxX64Main")) kotlin.srcDir(upstream.map { it.dir("$set/kotlin") })
            if (set == "desktopNativeMain" && module.sharedFromMacos.isNotEmpty()) kotlin.srcDir(sharedFromMacos)
            // Compose's set for every JetBrains target is what the native desktops see past what Android does.
            if (set == "nonAndroidMain") kotlin.srcDir(upstream.map { it.dir("jbMain/kotlin") })
            languageSettings {
                optIn("kotlin.RequiresOptIn")
                optIn("kotlinx.cinterop.ExperimentalForeignApi")
                optIn("kotlin.experimental.ExperimentalNativeApi")
                module.optIns.forEach(::optIn)
            }
        }
        sourceSets.getByName("commonMain").dependencies {
            for (dependency in module.api) api(if (dependency.startsWith(":")) project(dependency) else dependency)
            for (dependency in module.implementation) implementation(if (dependency.startsWith(":")) project(dependency) else dependency)
        }
        compilerOptions {
            freeCompilerArgs.addAll("-Xexpect-actual-classes", "-Xcontext-parameters")
        }
    }
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach { dependsOn(composeSources) }
}

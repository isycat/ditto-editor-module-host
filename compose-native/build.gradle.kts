import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.attributes.Attribute
import javax.inject.Inject

plugins {
    // ditto-build-logic's classes (LinuxLibraries) on this build's class path.
    id("com.isycat.native") apply false
}

// Compose's sources at the release the host builds against, fetched once into the build: only the parts built here.
val composeVersion = libs.versions.compose.get()
/** This build's revision of Compose's release: raised with every change to what it publishes. */
val revision = 10
val composeRelease = "v$composeVersion"
val sources = layout.buildDirectory.dir("compose-sources")

/**
 * A release's sources fetched from git, only [paths] of them, as `git clone --sparse` then `sparse-checkout set`: git
 * run itself, not through a shell, as Windows has none of its own.
 */
abstract class GitSources @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input abstract val repository: Property<String>
    @get:Input abstract val release: Property<String>
    @get:Input abstract val paths: ListProperty<String>
    @get:OutputDirectory abstract val target: DirectoryProperty

    @TaskAction
    fun fetch() {
        val directory = target.get().asFile
        directory.deleteRecursively()
        exec.exec {
            commandLine(
                // Compose's deepest paths pass Windows' old limit of 260 characters.
                "git", "-c", "advice.detachedHead=false", "clone", "--config", "core.longpaths=true", "-q", "--depth", "1",
                "--branch", release.get(), "--filter=blob:none", "--sparse", repository.get(), directory.path,
            )
        }
        exec.exec { commandLine(listOf("git", "-C", directory.path, "sparse-checkout", "set") + paths.get()) }
    }
}

val composeSources by tasks.registering(GitSources::class) {
    description = "Fetches Compose's sources at $composeRelease."
    repository = "https://github.com/JetBrains/compose-multiplatform-core.git"
    release = composeRelease
    // The sources of the modules built here, alone.
    paths = provider { modules.values.map { "${it.upstream}/src" } }
    target = sources
}

// skiko's Kotlin at the release the host takes (skiko/: its Windows library).
tasks.register<GitSources>("skikoSources") {
    description = "Fetches skiko's Kotlin sources."
    repository = "https://github.com/JetBrains/skiko.git"
    release = "v${libs.versions.skiko.get()}"
    paths = listOf("skiko/src/commonMain/kotlin", "skiko/src/nativeJsMain/kotlin", "skiko/src/nativeMain/kotlin")
    target = layout.buildDirectory.dir("skiko-sources")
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
    /**
     * Compose's files this build leaves out, by source set, for its own beside them: those that take a main thread's
     * dispatcher from kotlinx.coroutines, which has none on Linux or Windows (DesktopNativeMainThread).
     */
    val replaced: Map<String, List<String>> = emptyMap(),
)

val collection = "androidx.collection:collection:1.6.0"
val annotation = "androidx.annotation:annotation:1.9.1"
val runtime = "org.jetbrains.compose.runtime:runtime:$composeVersion"
val saveable = "org.jetbrains.compose.runtime:runtime-saveable:$composeVersion"
val collectionInternal = "org.jetbrains.compose.collection-internal:collection:1.10.0"
val annotationInternal = "org.jetbrains.compose.annotation-internal:annotation:1.10.0"
val atomicfu = "org.jetbrains.kotlinx:atomicfu:0.28.0"
val coroutines = "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0"
val skiko = "org.jetbrains.skiko:skiko:${libs.versions.skiko.get()}"

val modules = mapOf(
    "ui-util" to Module("compose/ui/ui-util", implementation = listOf(collection, runtime, atomicfu)),
    "ui-geometry" to Module("compose/ui/ui-geometry", api = listOf(annotation), implementation = listOf(runtime, ":ui-util")),
    "ui-unit" to Module(
        "compose/ui/ui-unit", api = listOf(annotation, ":ui-geometry"),
        implementation = listOf(collection, runtime, ":ui-util", annotationInternal, collectionInternal, atomicfu),
    ),
    "ui-graphics" to Module(
        "compose/ui/ui-graphics", api = listOf(annotation, ":ui-unit", skiko),
        implementation = listOf(collection, runtime, ":ui-util", collectionInternal, atomicfu),
    ),
    "ui-text" to Module(
        "compose/ui/ui-text", api = listOf(":ui-graphics", ":ui-unit"),
        implementation = listOf(collection, runtime, saveable, ":ui-util", collectionInternal, atomicfu, coroutines),
        optIns = listOf("androidx.compose.ui.text.ExperimentalTextApi"),
        replaced = mapOf("commonMain" to listOf("androidx/compose/ui/text/platform/Dispatcher.kt")),
    ),
    // Compose's Skia side of graphics and text (1.13): what ui-graphics and ui-text draw and lay out with.
    "ui-skiko" to Module(
        "compose/ui/ui-skiko", api = listOf(":ui-graphics", ":ui-text", skiko),
        implementation = listOf(runtime, ":ui-util", atomicfu),
    ),
    "ui-backhandler" to Module(
        "compose/ui/ui-backhandler", api = listOf(runtime, ":ui-util"),
        implementation = listOf("androidx.navigationevent:navigationevent-compose:1.1.0"),
    ),
    "ui" to Module(
        "compose/ui/ui",
        api = listOf(
            saveable, ":ui-geometry", ":ui-graphics", ":ui-text", ":ui-unit", ":ui-util", ":ui-skiko", skiko,
            "androidx.compose.runtime:runtime-retain:$composeVersion", "androidx.savedstate:savedstate-compose:1.4.0",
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
        replaced = mapOf("nonJvmMain" to listOf("androidx/compose/ui/Actuals.nonJvm.kt")),
        // Compose's macOS keys are plain Kotlin: every native desktop names its keys with them.
        sharedFromMacos = listOf("Key.macos.kt"),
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
        implementation = listOf(":foundation-layout", ":ui-text", ":ui-util", ":ui-skiko", atomicfu, skiko, "androidx.graphics:graphics-shapes:1.1.0"),
        optIns = listOf("androidx.compose.foundation.ExperimentalFoundationApi"),
        sharedFromMacos = listOf(
            "Clickable", "Overscroll", "RequestFocusOnClick", "LazyList", "CoreTextField", "TextFieldPointerModifier",
            "TouchMode", "TextFieldCoreModifier", "TextFieldKeyEventHandler", "TextFieldMagnifierNode", "SelectionController",
            "DefaultTextSelectionColors", "SelectionGestures", "SelectionHandles", "Scrollable", "TextFieldScroll", "ContextMenu", "SelectionManager",
            "TextFieldSelectionManager", "BasicTextField",
        ).map { "$it.macos.kt" },
    ),
)

/** Compose's own coordinates of a module named `:name` here, else [dependency] as it is. */
fun coordinates(dependency: String): String {
    val name = dependency.removePrefix(":").takeIf { it != dependency } ?: return dependency
    return "${jetbrainsModule(name)}:$composeVersion"
}

/** The group and name Compose publishes [name] under: org.jetbrains.compose.<its directory in Compose's tree>. */
fun jetbrainsModule(name: String): String =
    "org.jetbrains.compose.${modules.getValue(name).upstream.split('/')[1]}:$name"

// repo.isycat.com keeps each version of a module as first published and refuses it again (400): a publication whose
// version it already lists is left as it is. So a module unchanged since its last revision (skiko, which has its own) is
// not sent again, and a run that stopped part way publishes the rest when run again.
subprojects {
    tasks.withType<PublishToMavenRepository>().configureEach {
        onlyIf("its version is not on repo.isycat.com yet") {
            val listed = runCatching {
                uri("https://repo.isycat.com/com/isycat/compose/${publication.artifactId}/maven-metadata.xml").toURL().readText()
            }.getOrDefault("")
            "<version>${publication.version}</version>" !in listed
        }
    }
}

subprojects {
    // The Linux desktop's libraries, which Kotlin/Native's sysroot lacks, for linuxX64 bindings and programs.
    ditto.gradle.LinuxLibraries.apply(this)
    val module = modules[name] ?: return@subprojects
    // Each module's publication names its Compose neighbours by Compose's coordinates, so a build that adds this
    // module's Linux and Windows variants to Compose's own (ComposeNativeVariants) resolves one Compose; here they are
    // the projects built beside it.
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            for (other in modules.keys) substitute(module(jetbrainsModule(other))).using(project(":$other"))
            substitute(module("com.isycat.compose:skiko-mingwx64")).using(project(":skiko"))
        }
    }
    dependencies.components.withModule("org.jetbrains.skiko:skiko", SkikoForWindows::class.java)
    apply(plugin = "org.jetbrains.kotlin.multiplatform")
    apply(plugin = "org.jetbrains.kotlin.plugin.compose")
    apply(plugin = "maven-publish")
    // To repo.isycat.com from the host's publish-compose workflow (ISYCAT_REPO_MASTER_TOKEN), and to mavenLocal.
    configure<PublishingExtension> {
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
    group = "com.isycat.compose"
    // Compose's version, then this build's revision of it: ditto.gradle.ComposeNativeVariants.REVISION names the one programs take.
    version = "$composeVersion-$revision"
    val upstream = rootProject.tasks.named("composeSources").map { sources.get().dir("${module.upstream}/src") }
    val sharedFromMacos = tasks.register<Sync>("sharedFromMacos") {
        dependsOn(composeSources)
        from(upstream.map { it.dir("macosMain/kotlin") }) { include { it.isDirectory || it.name in module.sharedFromMacos } }
        includeEmptyDirs = false
        into(layout.buildDirectory.dir("shared-from-macos"))
    }
    configure<KotlinMultiplatformExtension> {
        // Each native desktop by the name of its own directories: linux, mingw.
        for ((target, system) in listOf(linuxX64() to "linux", mingwX64() to "mingw")) target.apply {
            // A module's bindings to the system's own libraries (src/nativeInterop/cinterop/<system>/<name>.def).
            val defs = project.file("src/nativeInterop/cinterop/$system").listFiles { f -> f.extension == "def" }.orEmpty()
            compilations.getByName("main").cinterops { for (def in defs) create(def.nameWithoutExtension) { definitionFile.set(def) } }
            // A module's additions to its library's manifest (src/<system>Main/klib.manifest): linker options its programs take.
            val manifest = project.file("src/${system}Main/klib.manifest")
            if (manifest.exists()) {
                compilations.getByName("main").compileTaskProvider.configure {
                    inputs.file(manifest)
                    compilerOptions.freeCompilerArgs.addAll("-manifest", manifest.path)
                }
            }
        }
        // Compose's own source sets, in the order each sees the last, then the native desktops' own: what the JVM
        // desktop does in plain Kotlin, shared (desktopNative), and each system's.
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        applyHierarchyTemplate {
            common {
                group("nonAndroid") {
                    group("skiko") {
                        // What every target but Android and the web shares (Compose 1.13's ui-skiko).
                        group("nonAndroidExcludingWeb") {
                        group("skikoExcludingWeb") {
                            group("nonJvm") {
                                group("native") {
                                    group("desktopNative") {
                                        group("linux") { withLinuxX64() }
                                        group("mingw") { withMingwX64() }
                                    }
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
            if (set.endsWith("Main") && set !in setOf("desktopNativeMain", "linuxMain", "linuxX64Main", "mingwMain", "mingwX64Main")) kotlin.srcDir(upstream.map { it.dir("$set/kotlin") })
            if (set == "desktopNativeMain" && module.sharedFromMacos.isNotEmpty()) kotlin.srcDir(sharedFromMacos)
            // Compose's set for every JetBrains target is what the native desktops see past what Android does.
            if (set == "nonAndroidMain") kotlin.srcDir(upstream.map { it.dir("jbMain/kotlin") })
            module.replaced[set]?.let { files -> kotlin.exclude { it.path in files } }
            languageSettings {
                optIn("kotlin.RequiresOptIn")
                optIn("kotlinx.cinterop.ExperimentalForeignApi")
                optIn("kotlin.experimental.ExperimentalNativeApi")
                module.optIns.forEach(::optIn)
            }
        }
        sourceSets.getByName("commonMain").dependencies {
            for (dependency in module.api) api(coordinates(dependency))
            for (dependency in module.implementation) implementation(coordinates(dependency))
        }
        compilerOptions {
            freeCompilerArgs.addAll("-Xexpect-actual-classes", "-Xcontext-parameters")
            // Compose's sources at the language they are written in (Compose's own build: Kotlin 2.2), by a newer compiler.
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
        }
    }
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach { dependsOn(composeSources) }
    // Each system's library is what this build makes: a program takes Compose's own common metadata from Compose's
    // publication and only the system's library from here (ditto.gradle.ComposeNativeVariants), so the shared source
    // sets are compiled into each system's library and never on their own.
    tasks.matching { it.name.startsWith("compile") && it.name.endsWith("KotlinMetadata") }.configureEach { enabled = false }
}

/**
 * Skiko for Windows native, which JetBrains does not publish: skiko's own coordinates get a mingwX64 variant whose one
 * dependency is this build's (:skiko, published as com.isycat.compose:skiko-mingwx64), as the host's programs see it
 * (ditto.gradle.ComposeNativeVariants).
 */
@CacheableRule
abstract class SkikoForWindows : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        val version = context.details.id.version
        context.details.addVariant("mingwX64ApiElements-published") {
            attributes {
                attribute(Attribute.of("org.gradle.category", String::class.java), "library")
                attribute(Attribute.of("org.gradle.jvm.environment", String::class.java), "non-jvm")
                attribute(Attribute.of("org.gradle.usage", String::class.java), "kotlin-api")
                attribute(Attribute.of("org.jetbrains.kotlin.platform.type", String::class.java), "native")
                attribute(Attribute.of("org.jetbrains.kotlin.native.target", String::class.java), "mingw_x64")
            }
            withDependencies { add("com.isycat.compose:skiko-mingwx64:$version") }
        }
    }
}

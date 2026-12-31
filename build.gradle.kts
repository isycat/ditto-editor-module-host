import ditto.gradle.opensWindows
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget

plugins {
    // The root's own `check` (in `build`), for the repository's checks below.
    base
    // ditto-build-logic's classes (HeadlessDisplay) on the root's class path, for the integration tests.
    id("com.isycat.native") apply false
    // Uploads all modules' packages together, and fails a release that lacks a target the last one had.
    id("com.isycat.enhanced-maven-publish") version "1.0.0"
}

// The modules a program takes on its own beside the host, which a fix of theirs can be published for alone, as the next last
// number (0.70.1), on a host already published (0.70.0): -Pversion=0.70.0 -PgithubVersion=0.70.1 (docs/github-module.md).
val githubModules = setOf("ditto-components-github-engine", "ditto-components-github")
val githubVersion: String? = providers.gradleProperty("githubVersion").orNull
githubVersion?.let { ditto.gradle.HostModules.check(host = providers.gradleProperty("version").get(), alone = it) }

allprojects {
    // compose-kmp's skiko for macOS' native programs, whose text shaping frees what it makes (ditto.gradle.SkikoOnMacos).
    ditto.gradle.SkikoOnMacos.apply(this)
    // Skia's Windows DLL beside each Windows program and test (ditto.gradle.SkiaWindowsRuntime).
    ditto.gradle.SkiaWindowsRuntime.apply(this)
    // As many Kotlin/Native links at once as the heap holds: more ran it out (ditto.gradle.NativeLinks).
    ditto.gradle.NativeLinks.apply(this)
    // Skia's Linux library (skiko) carries its native code as archives inside its own, which the Kotlin/Native compiler's
    // cache of it leaves out: a program linked from the cache misses every org_jetbrains_skia_* function.
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        the<KotlinMultiplatformExtension>().targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>()
            .matching { it.konanTarget == org.jetbrains.kotlin.konan.target.KonanTarget.LINUX_X64 }
            .configureEach {
                binaries.all {
                    // Linux programs and tests link on Linux, where they run: linked on Windows, skiko's Linux bridges
                    // lose Skia's symbols (undefined SkPaint, SkColorSpace members, CI 12-09).
                    linkTaskProvider.configure { enabled = System.getProperty("os.name") == "Linux" }
                    @OptIn(org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeCacheApi::class)
                    disableNativeCache(
                        org.jetbrains.kotlin.gradle.plugin.mpp.DisableCacheInKotlinVersion.`2_4_21`,
                        "skiko's linuxX64 klib embeds Skia's static archives, which its compiler cache does not link",
                    )
                }
            }
    }
    // A CI job checks its own system's native target (build.yml names it with -Pditto.system): the JVM, every system's,
    // and the native target it runs. The other targets are built and tested by the jobs that run them: the Linux job also
    // compiles every target's main code, as the ABI check reads each klib.
    // Every target is tested where the property is unset.
    providers.gradleProperty("ditto.system").orNull?.let { system ->
        val own = mapOf("linux" to listOf("linuxX64", "wasmJs"), "windows" to listOf("mingwX64"), "macos" to listOf("macosArm64"))
            .getOrElse(system) { throw GradleException("ditto.system is linux, windows or macos, not $system") }
        // toolkit-updates' alone, which do nothing in it: compiled by the Linux job.
        val others = listOf("linuxX64", "wasmJs", "mingwX64", "macosArm64", "iosArm64", "iosSimulatorArm64") - own.toSet()
        tasks.configureEach {
            // A target's tasks are named for it either way: `mingwX64Test`, `linkDebugTestMingwX64`.
            val ofOther = others.any { name.startsWith(it) || name.endsWith(it.replaceFirstChar(Char::uppercase)) }
            // The Linux job also compiles every target's main code and checks the ABI (klib dumps of every target, inferred
            // where this system cannot compile one); the others' jobs leave both to it, and to publishing.
            val skipped = ofOther && (system != "linux" || name.contains("Test") || name.startsWith("link"))
            val abi = system != "linux" && (name == "checkKotlinAbi" || name == "internalDumpKotlinAbi")
            // A system's job in two parts (-Pditto.part): `jvm` leaves out this system's native tests and links, `native`
            // the JVM's test runs.
            val part = providers.gradleProperty("ditto.part").orNull
            val ofOwn = own.any { name.startsWith(it) || name.endsWith(it.replaceFirstChar(Char::uppercase)) } && (name.contains("Test") || name.startsWith("link"))
            // Their classes are built still: a native test starts a JVM from them (the bridge's).
            // :editor-module-bridge:jvmTest loads the host's native bridgeProbe shared library, so it runs with `native`.
            val bridgeProbe = path == ":editor-module-bridge:jvmTest"
            // On Windows the window's two pictures are compared with `native` (:editor-module-frame:nativePicture); macOS' in
            // a job of their own.
            val picture = system == "windows" && path == ":editor-module-frame:jvmTest"
            val ofJvm = (name == "test" || name == "jvmTest" || name == "integrationTest") && !bridgeProbe && !picture
            val apart = (part == "jvm" && (ofOwn || bridgeProbe)) || (part == "native" && ofJvm)
            if (skipped || abi || apart) onlyIf("another job checks this") { false }
        }
    }
    group = "com.isycat"
    // The list of versions goes with a fix of the GitHub modules: it names that fix and the host it is for.
    version = githubVersion?.takeIf { name in githubModules || name == "ditto-versions" } ?: providers.gradleProperty("version").get()
    // Tests and programs the build starts name files in every character, whatever the locale (ditto.gradle.Utf8Locale).
    tasks.configureEach { if (this is org.gradle.process.ProcessForkOptions) ditto.gradle.Utf8Locale.apply(this) }
}

// Kotlin's two yarn installs, the build's own (kotlinWasmNpmInstall) and its tools' (kotlinWasmToolingSetup), share yarn's
// one-per-machine lock (--mutex network). Yarn 1.22's install that waits on it stops, exit 0, without installing once the
// holder's server drops the waiting connection, about 90 s in (tested 12-10 on Node 25), and kotlinWasmStoreYarnLock then
// finds no yarn.lock (HOST-CI-YARN-LOCK, Windows CI). So the two never run at once.
tasks.matching { it.name == "kotlinWasmToolingSetup" }.configureEach { mustRunAfter("kotlinWasmNpmInstall") }

subprojects {
    // Every module but the samples publishes: to repo.isycat.com (or its /private) from the publish workflow
    // (ISYCAT_REPO_MASTER_TOKEN), and to mavenLocal for a program built beside a checkout of this one.
    // A GitHub module with no code in it yet is not published, nor named to programs.
    val empty = name in githubModules && !ditto.gradle.HostModules.hasCode(project)
    if (path !in setOf(":editor-module-sample", ":editor-module-browser-app", ":editor-module-desktop-app") && !empty) publishes()

    // Each module's jar carries the notice of the files others made that it holds (third-party/third-party.txt), which a
    // program taking it passes on (ditto.gradle.ModuleNotices).
    val notices = tasks.register<ditto.gradle.ModuleNotices>("moduleNotices") {
        val repository = rootProject.layout.projectDirectory
        registry.set(repository.file("third-party/third-party.txt"))
        root.set(repository)
        module.set(project.name)
        texts.from(repository.dir("third-party").asFileTree.matching { include("third-party.txt") })
        texts.from(provider { ditto.gradle.ThirdPartyRegistry.read(repository.file("third-party/third-party.txt").asFile).entries
            .filter { it.kind == "file" && project.name in it.projects }.flatMap { it.texts }.map { repository.file(it) } })
        output.set(layout.buildDirectory.dir("module-notices"))
    }
    tasks.withType<Jar>().matching { it.name == "jar" || it.name == "jvmJar" }.configureEach { from(notices) }

    // A jar holds the same bytes whenever it holds the same files.
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    // What the module's crashed test processes left in build/crashes, gathered into reports and printed.
    if (path != ":toolkit-crash") {
        // The crash reports tool (toolkit-crash), each module's own to resolve.
        val crashTool = configurations.create("crashTool") {
            isCanBeConsumed = false
            attributes {
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            }
        }
        dependencies { crashTool(project(":toolkit-crash")) }
        val crashes = layout.buildDirectory.dir("crashes")
        tasks.register<JavaExec>("gatherCrashes") {
            description = "Prints the crash reports the module's test processes left, gathered from build/crashes."
            group = "verification"
            classpath = crashTool
            mainClass.set("toolkit.crash.CrashCliKt")
            argumentProviders += CommandLineArgumentProvider { listOf("gather", crashes.get().asFile.absolutePath) }
            onlyIf { crashes.get().asFile.list()?.isNotEmpty() == true }
        }
    }

    // Two kinds of test. Unit tests, in src/test (src/jvmTest, src/commonTest), are `test` (`jvmTest`): headless.
    // Integration tests, in src/integrationTest, are `integrationTest`: they open windows, on a display of their own on
    // Linux (HeadlessDisplay). They see everything of the module and of its unit tests.
    plugins.withId("org.jetbrains.kotlin.jvm") {
        val sourceSets = the<SourceSetContainer>()
        val main = sourceSets["main"]
        val test = sourceSets["test"]
        val integration = sourceSets.create("integrationTest") {
            compileClasspath += main.output + test.output
            runtimeClasspath += main.output + test.output
        }
        configurations[integration.implementationConfigurationName].extendsFrom(configurations[test.implementationConfigurationName])
        configurations[integration.runtimeOnlyConfigurationName].extendsFrom(configurations[test.runtimeOnlyConfigurationName])
        the<KotlinJvmProjectExtension>().target.compilations.run { getByName("integrationTest").associateWith(getByName("test")) }
        integrationTestTask(integration.output.classesDirs, integration.runtimeClasspath, unit = "test")
    }
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        the<KotlinMultiplatformExtension>().targets.withType<KotlinJvmTarget>().configureEach {
            val test = compilations.getByName("test")
            val integration = compilations.create("integrationTest") { associateWith(test) }
            configurations[integration.compileDependencyConfigurationName].extendsFrom(configurations[test.compileDependencyConfigurationName])
            configurations[integration.runtimeDependencyConfigurationName!!].extendsFrom(configurations[test.runtimeDependencyConfigurationName!!])
            integrationTestTask(
                integration.output.classesDirs,
                files(integration.output.allOutputs, test.output.allOutputs, compilations.getByName("main").output.allOutputs, integration.runtimeDependencyFiles),
                unit = "${name}Test",
            )
        }
    }

    tasks.withType<Test>().configureEach {
        // A failing test prints its whole stack trace, every cause with its own.
        testLogging {
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            showCauses = true
            showStackTraces = true
        }
        // Every test runs with the agent that keeps the windows it opens from taking the focus (toolkit-test-agent).
        if (project.path != ":toolkit-test-agent") {
            val agent = project(":toolkit-test-agent").let { it.layout.buildDirectory.file("libs/toolkit-test-agent-${it.version}.jar") }
            dependsOn(":toolkit-test-agent:jar")
            inputs.file(agent).withPropertyName("testAgent")
            jvmArgumentProviders += CommandLineArgumentProvider { listOf("-javaagent:${agent.get().asFile.absolutePath}") }
        }
        // A test process that runs past this is stopped with every thread's stack printed (the agent's Watchdog).
        systemProperty("toolkit.test.timeoutMinutes", providers.gradleProperty("toolkit.test.timeoutMinutes").getOrElse("25"))
        // The product the toolkit keeps its directories and properties for in tests (toolkit.files.Product).
        systemProperty("toolkit.product", "toolkit")
        systemProperty("toolkit.company", "isycat")
        jvmArgs("--enable-native-access=ALL-UNNAMED", "-XX:CICompilerCount=2", "-XX:TieredStopAtLevel=1")
        // Two malloc arenas: a test JVM's threads each kept one of 64 MB otherwise.
        environment("MALLOC_ARENA_MAX", "2")
        maxHeapSize = "1g"
        // A test process that crashes leaves its report in the module's build/crashes, printed once the tests end.
        val crashes = layout.buildDirectory.dir("crashes")
        val stoppedTests = rootProject.layout.buildDirectory.dir("stopped-tests")
        doFirst { crashes.get().asFile.mkdirs() }
        jvmArgumentProviders += CommandLineArgumentProvider {
            val directory = crashes.get().asFile.absolutePath
            listOf("-Dtoolkit.crash.directory=$directory", "-XX:ErrorFile=$directory${File.separator}hs_err_pid%p.log", "-Dtoolkit.test.stoppedDirectory=${stoppedTests.get().asFile.absolutePath}")
        }
        if (project.path != ":toolkit-crash") finalizedBy("gatherCrashes")
    }
}

/** Publishes the module: its jar with its sources, or each multiplatform target's. */
fun Project.publishes() {
    apply(plugin = "maven-publish")
    extensions.configure<PublishingExtension> {
        repositories {
            maven {
                name = "isycat"
                url = uri(providers.gradleProperty("publishTo").getOrElse("https://repo.isycat.com"))
                credentials(HttpHeaderCredentials::class) {
                    name = "Authorization"
                    value = "Bearer " + System.getenv("ISYCAT_REPO_MASTER_TOKEN")
                }
                authentication { create<HttpHeaderAuthentication>("header") }
            }
        }
        publications.withType<MavenPublication>().configureEach {
            pom {
                url.set("https://github.com/isycat/ditto-editor-module-host")
                scm {
                    url.set("https://github.com/isycat/ditto-editor-module-host")
                    connection.set("scm:git:https://github.com/isycat/ditto-editor-module-host.git")
                }
            }
        }
    }
    // The module's public API as programs compile against it, recorded in its api/ directory (Kotlin's ABI validation):
    // `check` fails where the API changed and the record did not (`./gradlew updateKotlinAbi` rewrites it). A change that
    // breaks programs built on the last release is then a deliberate one, released as a new minor version with its
    // consumers rebuilt on it together.
    // Modules with no Kotlin (toolkit-crash-native) have no API to record.
    val checksAbi = { tasks.matching { it.name == "check" }.configureEach { dependsOn("checkKotlinAbi") } }
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    plugins.withId("org.jetbrains.kotlin.jvm") {
        the<KotlinJvmProjectExtension>().abiValidation()
        checksAbi()
    }
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        // A machine that cannot build a target (macOS's, off a Mac) keeps that target's recorded API as it is.
        the<KotlinMultiplatformExtension>().abiValidation {
            keepLocallyUnsupportedTargets.set(true)
        }
        checksAbi()
    }
    // A Kotlin/JVM or Java module publishes its jar with its sources; a multiplatform one publishes each target itself.
    plugins.withId("java") {
        if (!plugins.hasPlugin("org.jetbrains.kotlin.multiplatform")) {
            extensions.configure<JavaPluginExtension> { withSourcesJar() }
            extensions.configure<PublishingExtension> {
                publications.create<MavenPublication>("maven") { from(components["java"]) }
            }
        }
    }
}

fun Project.integrationTestTask(classes: FileCollection, classpath: FileCollection, unit: String) {
    tasks.register<Test>("integrationTest") {
        description = "Runs the integration tests: in windows, or starting programs."
        group = "verification"
        testClassesDirs = classes
        this.classpath = classpath
        shouldRunAfter(unit)
        opensWindows()
    }
}

/** Generated and vendored files the repository's checks do not read. */
val notSources = arrayOf("**/build/**", "**/.gradle/**", "**/.kotlin/**", "**/node_modules/**", "kotlin-js-store/**")

/**
 * Every source file that calls one system's own APIs has a counterpart for the others, as `platform-code.txt` records,
 * and the known gaps there only shrink (ditto.gradle.PlatformCodeCheck). Part of `check`.
 */
val platformCode by tasks.registering(ditto.gradle.PlatformCodeCheck::class) {
    description = "Checks that platform code has a counterpart for Windows, Linux and macOS (platform-code.txt)."
    group = "verification"
    root.set(layout.projectDirectory)
    manifest.set(layout.projectDirectory.file("platform-code.txt"))
    sources.from(
        fileTree(layout.projectDirectory) {
            include("**/src/main/**", "**/src/*Main/**", "**/src/native/**", "**/*.gradle.kts")
            exclude(*notSources)
        },
    )
    report.set(layout.buildDirectory.file("reports/platform-code.txt"))
    found.set(layout.buildDirectory.file("platform-code/found.txt"))
}

/**
 * A program starts something for the person at it through toolkit.shell.Outside alone, and every other program it
 * starts shows no window, as `outside-programs.txt` records (ditto.gradle.OutsideProgramsCheck). Part of `check`.
 */
val outsidePrograms by tasks.registering(ditto.gradle.OutsideProgramsCheck::class) {
    description = "Checks that programs are started for the person through toolkit.shell.Outside alone (outside-programs.txt)."
    group = "verification"
    root.set(layout.projectDirectory)
    manifest.set(layout.projectDirectory.file("outside-programs.txt"))
    sources.from(
        fileTree(layout.projectDirectory) {
            include("**/src/main/**/*.kt", "**/src/main/**/*.java", "**/src/*Main/**/*.kt", "**/src/*Main/**/*.java")
            exclude(*notSources, "ditto-build-logic/**")
        },
    )
    tests.from(
        fileTree(layout.projectDirectory) {
            include("**/src/test/**/*.kt", "**/src/test/**/*.java", "**/src/*Test/**/*.kt", "**/src/*Test/**/*.java")
            exclude(*notSources, "ditto-build-logic/**")
        },
    )
    report.set(layout.buildDirectory.file("reports/outside-programs.txt"))
}

/**
 * The host and its toolkit are for any program, so no file here names one (`product-free.txt`, ditto.gradle.ProductFree).
 * Part of `check`.
 */
val productFree by tasks.registering(ditto.gradle.ProductFree::class) {
    description = "Checks that no file of this repository names a product (product-free.txt)."
    group = "verification"
    names.set(layout.projectDirectory.file("product-free.txt"))
    root.set(layout.projectDirectory)
    files.from(fileTree(layout.projectDirectory) {
        exclude(*notSources, "product-free.txt", ".git/**", "**/target/**", "**/.idea/**")
    })
    passed.set(layout.buildDirectory.file("product-free/passed.txt"))
}

/**
 * Code Linux and Windows native compile never names `Dispatchers.Main`, which kotlinx.coroutines lacks on those two
 * systems (ditto.gradle.NativeMainDispatcherCheck). Part of `check`.
 */
val nativeMainDispatcher by tasks.registering(ditto.gradle.NativeMainDispatcherCheck::class) {
    description = "Checks that code Linux and Windows native compile never names Dispatchers.Main."
    group = "verification"
    root.set(layout.projectDirectory)
    buildScripts.from(fileTree(layout.projectDirectory) { include("**/build.gradle.kts"); exclude(*notSources) })
    sources.from(
        fileTree(layout.projectDirectory) {
            ditto.gradle.NativeMainDispatcherCheck.SOURCE_SETS.forEach { include("**/src/$it/**/*.kt") }
            exclude(*notSources)
        },
    )
    report.set(layout.buildDirectory.file("reports/native-main-dispatcher.txt"))
}

/** LWJGL's modules the host calls, at [version], for [lwjglVersions]. */
fun lwjglAt(version: Provider<String>): FileCollection = configurations.detachedConfiguration(
    *listOf("lwjgl", "lwjgl-jawt", "lwjgl-nfd", "lwjgl-opengl", "lwjgl-egl").map { dependencies.create("org.lwjgl:$it:${version.get()}") }.toTypedArray(),
).apply { isTransitive = false }

/**
 * Every use the modules make of LWJGL is there in the LWJGL they are built on and in the newer one a program may bring
 * (ditto.gradle.LwjglVersionsCheck). Part of `check`.
 */
val lwjglVersions by tasks.registering(ditto.gradle.LwjglVersionsCheck::class) {
    description = "Checks that every LWJGL member the modules use is there in both LWJGL versions programs run on."
    group = "verification"
    subprojects.forEach { module -> modules.from(module.tasks.withType<Jar>().matching { it.name == "jar" || it.name == "jvmJar" }) }
    older.from(lwjglAt(libs.versions.lwjgl))
    newer.from(lwjglAt(libs.versions.lwjgl34))
    forNewer.add("toolkit.lwjgl.ClosureFunction")
    report.set(layout.buildDirectory.file("reports/lwjgl-versions.txt"))
}

tasks.named("check") { dependsOn(platformCode, outsidePrograms, productFree, nativeMainDispatcher, lwjglVersions) }

// A module's part in another runtime than its interface (docs/module-bridge.md): a JVM part (a compiler, an analysis)
// used by a native host, started inside the host's process on first use; in a JVM host, the part made beside the
// module and called directly. No interface of its own, so every program, native ones included, can take it.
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

    sourceSets {
        commonMain.dependencies {
            api(project(":editor-module-api"))
            api(libs.kotlinx.coroutines.core)
        }
        jvmMain.dependencies {
            implementation(libs.jna.platform)
        }
        nativeMain.dependencies {
            // The program's end, told of the JVM's threads (toolkit.shell.ProgramEnd).
            implementation(project(":toolkit-shell"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            // What a JVM inside a native program starts for the person (toolkit.shell.Outside).
            implementation(project(":toolkit-shell"))
        }
    }
}

// The native tests start a JVM inside themselves, with this module's JVM classes and its tests' (the part they call)
// on its class path: the Java the build runs on, as a terminal's would be found.
val jvmPart = kotlin.jvm().compilations.getByName("test").runtimeDependencyFiles!! +
    files(kotlin.jvm().compilations.getByName("test").output.allOutputs, kotlin.jvm().compilations.getByName("main").output.allOutputs)
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    dependsOn("jvmTestClasses")
    val part: FileCollection = jvmPart
    inputs.files(part)
    // One entry a line: a Windows path has a colon of its own.
    doFirst { environment("DITTO_BRIDGE_TEST_CLASS_PATH", part.files.joinToString("\n")) }
    environment("JAVA_HOME", javaLauncher().get().metadata.installationPath.asFile.path)
}

// The keeper a packaged program has beside it, which a test puts there (OutlivesTheProgramTest).
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().matching { it.name == "linuxX64Test" }.configureEach {
    dependsOn(":toolkit-single-native:linuxKeeper")
    environment("DITTO_BRIDGE_TEST_KEEPER", project(":toolkit-single-native").layout.buildDirectory.dir("native-linux-keeper").get().asFile.path)
}

fun javaLauncher() = project.extensions.getByType<JavaToolchainService>().launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }

// A JVM test calls the service exported by this system's Kotlin/Native test compilation.
kotlin.targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
    if (konanTarget == org.jetbrains.kotlin.konan.target.HostManager.host) {
        val tests = compilations.getByName("test")
        binaries.sharedLib("bridgeProbe", listOf(org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG)) {
            compilation = tests
            val library = outputFile
            val link = linkTaskProvider
            tasks.named<Test>("jvmTest") {
                dependsOn(link)
                inputs.file(library)
                systemProperty("bridge.probe", library.absolutePath)
            }
        }
    }
}

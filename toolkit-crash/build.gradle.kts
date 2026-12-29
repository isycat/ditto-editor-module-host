// Crash reports: the breadcrumbs a program keeps as it runs, the reports a crash leaves, gathered on the next launch,
// and the in-process native crash handler (toolkit-crash-native/src/native/crash.c). A JVM loads the handler through JNI
// from toolkit-crash-native's jar where it is on the class path; a native program links it in (docs/native-services.md).
plugins {
    kotlin("multiplatform")
    id("com.isycat.native")
}

kotlin {
    jvmToolchain(21)
    jvm()
    macosArm64()
    linuxX64()
    mingwX64()
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlin.concurrent.atomics.ExperimentalAtomicApi")
    }
    // The handler, crash.c, linked into each native target with no JNI (crash.def): compiled by Kotlin/Native's own clang
    // for the target (KonanClangLibrary below), so no Zig, and no library file for the program to find.
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        compilations.getByName("main").cinterops.create("crash") {
            definitionFile.set(file("src/nativeInterop/cinterop/crash.def"))
            includeDirs(rootProject.file("toolkit-crash-native/src/native"))
        }
    }
    // Native systems share the run's session; mapping and locking its files is POSIX's on macOS and Linux, Windows' own there.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("native") {
                group("posix") {
                    group("apple") { withApple() }
                    group("linux") { withLinux() }
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Where its reports go: the install's directory, else the person's product directory.
            implementation(project(":toolkit-files"))
            // The breadcrumbs' records taken in turn by two writers (CrashContext).
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            // Where its native handler loads from.
            implementation(project(":toolkit-libraries"))
            // The native handler, in a jar of its own: a dedicated server, which ships no native code, leaves it out.
            runtimeOnly(project(":toolkit-crash-native"))
        }
    }
}

ditto.gradle.KonanClangLibrary.register(project, cinterop = "crash", library = "toolkit-crash") {
    sources.from(rootProject.file("toolkit-crash-native/src/native/crash.c"), rootProject.file("toolkit-crash-native/src/native/dump.c"))
    includes.from(rootProject.file("toolkit-crash-native/src/native/crash.h"), rootProject.file("toolkit-crash-native/src/native/dump.h"))
    // Its own frames named and walked in its reports.
    flags.set(listOf("-std=c11", "-fno-omit-frame-pointer", "-g", "-Wall", "-Wextra", "-Wno-unused-parameter"))
}

/*
 * Windows: the native tests as a program's library too, run by the single-file launcher in its own process
 * (ProgramLibraryTest). It exports nothing by a flag of its own, as a program's library doesn't: what the handler's C
 * code marks for export must leave the linker exporting the rest.
 */
kotlin.mingwX64 {
    binaries.sharedLib("programLibrary", listOf(org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG)) {
        compilation = compilations.getByName("test")
        val library = outputFile
        val link = linkTaskProvider
        val launchers = mapOf("launcher" to "native/toolkit/single/native/windows-x86_64/toolkit-single.exe", "consoleLauncher" to "native-console/toolkit/single/native/windows-x86_64/toolkit-single-console.exe")
            .map { (task, file) -> ":toolkit-single-native:$task" to project(":toolkit-single-native").layout.buildDirectory.file(file) }
        tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().matching { it.name == "mingwX64Test" }.configureEach {
            dependsOn(link)
            launchers.forEach { (task, _) -> dependsOn(task) }
            inputs.file(library)
            inputs.files(launchers.map { it.second })
            environment("PROGRAM_LIBRARY", library.absolutePath)
            environment("PROGRAM_LAUNCHERS", launchers.joinToString(";") { it.second.get().asFile.absolutePath })
        }
    }
}

/*
 * A multi-release jar (JEP 238): Java 22 and later load src/java22's classes from META-INF/versions/22 in place of
 * src/jvmMain's of the same names, Java 21 src/jvmMain's. There toolkit.crash.MappedFile maps through an arena, which Java
 * 22 made final. Compiled with the pinned Java (ditto.gradle.PinnedJava), which programs on the toolkit are packaged
 * with, for Java 22.
 */
val compileJava22 by tasks.registering(ditto.gradle.PinnedJavaCompile::class) {
    description = "Compiles src/java22 for Java 22 with the pinned Java."
    sources.from(fileTree("src/java22/java"))
    release.set(22)
    output.set(layout.buildDirectory.dir("classes/java/java22"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

val jvmJar = tasks.named<Jar>("jvmJar") {
    manifest { attributes("Multi-Release" to "true") }
    into("META-INF/versions/22") { from(compileJava22) }
}

// The unit tests again on the pinned Java, against the jar, so its Java 22 classes are the ones tested.
val testOnPinnedJava by tasks.registering(ditto.gradle.PinnedJavaTest::class) {
    description = "Runs the unit tests on the pinned Java, against the multi-release jar."
    group = "verification"
    val test = kotlin.jvm().compilations.getByName("test")
    testClasses.from(test.output.classesDirs)
    classpath.from(jvmJar, configurations.named(test.runtimeDependencyConfigurationName!!))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

// Beside it as it needs the pinned Java too: the class cache programs on the toolkit are packaged with (EDITOR-34).
val classArchive by tasks.registering(ditto.gradle.ClassArchiveCheck::class) {
    description = "Packages a small program and checks its class cache, as packaging does."
    group = "verification"
    gradleUserHome.set(gradle.gradleUserHomeDir)
    directory.set(layout.buildDirectory.dir("class-archive"))
}
tasks.named("check") { dependsOn(testOnPinnedJava, classArchive) }

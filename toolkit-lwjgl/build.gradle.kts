plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

/** Native libraries for every PC platform the toolkit runs on; packaging keeps those of the platform it packages on. */
val lwjglNatives = listOf("natives-windows", "natives-linux", "natives-macos", "natives-macos-arm64")

/**
 * What only LWJGL 3.4 has a type for (ClosureFunction), compiled against it and put in the module's own classes: the
 * module is built and published on LWJGL 3.3, and runs on whichever a program brings.
 */
val lwjgl34: SourceSet by sourceSets.creating

dependencies {
    "lwjgl34CompileOnly"(libs.lwjgl34.core)
    compileOnly(lwjgl34.output)
    testRuntimeOnly(lwjgl34.output)
    api(libs.lwjgl.core)
    // The pictures a view shares with the interface (SharedPictures), which the interface's OpenGL imports through LWJGL.
    api(project(":toolkit-pictures"))
    // AWT's native interface, which gives an AWT window's native handle (AwtHandles).
    implementation(libs.lwjgl.jawt)
    for (natives in lwjglNatives) runtimeOnly("org.lwjgl:lwjgl:${libs.versions.lwjgl.get()}:$natives")
    testImplementation(kotlin("test"))
}

tasks.jar { from(lwjgl34.output) }
tasks.named<Jar>("sourcesJar") { from(lwjgl34.allSource) }

/** What the tests run on, with LWJGL 3.4 in place of 3.3, as in a program that brings it. */
val lwjgl34TestRuntime: Configuration by configurations.creating {
    isCanBeConsumed = false
    extendsFrom(configurations.testImplementation.get(), configurations.testRuntimeOnly.get(), configurations.runtimeOnly.get())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
    val version = libs.versions.lwjgl34.get()
    resolutionStrategy.eachDependency { if (requested.group == "org.lwjgl") useVersion(version) }
}

val testOnLwjgl34 by tasks.registering(Test::class) {
    description = "Runs the unit tests on LWJGL 3.4."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(sourceSets.test.get().output, tasks.jar, lwjgl34TestRuntime)
}

// On Java 25, which programs are packaged with, LWJGL 3.4 makes callbacks with Java's foreign function API, not libffi.
val testOnPinnedJava by tasks.registering(ditto.gradle.PinnedJavaTest::class) {
    description = "Runs the unit tests on the pinned Java and LWJGL 3.4."
    group = "verification"
    testClasses.from(sourceSets.test.get().output.classesDirs)
    classpath.from(tasks.jar, lwjgl34TestRuntime)
    gradleUserHome.set(gradle.gradleUserHomeDir)
}
tasks.check { dependsOn(testOnLwjgl34, testOnPinnedJava) }

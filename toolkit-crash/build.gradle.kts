// Crash reports: the breadcrumbs a program keeps as it runs, the reports a crash leaves, gathered on the next
// launch, and the in-process native crash handler (toolkit-crash-native), loaded where its jar is on the class path.
plugins {
    kotlin("jvm")
    id("com.isycat.native")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Where its native handler loads from.
    implementation(project(":toolkit-libraries"))
    // Where its reports go: the install's directory, else the person's product directory.
    implementation(project(":toolkit-files"))
    // The native handler, in a jar of its own: a dedicated server, which ships no native code, leaves it out.
    runtimeOnly(project(":toolkit-crash-native"))
    testImplementation(kotlin("test"))
}

/*
 * A multi-release jar (JEP 238): Java 22 and later load src/java22's classes from META-INF/versions/22 in place of
 * src/main's of the same names, Java 21 src/main's. There toolkit.crash.MappedFile maps through an arena, which Java 22
 * made final. Compiled with the pinned Java (ditto.gradle.PinnedJava), which programs on the toolkit are packaged with,
 * for Java 22.
 */
val compileJava22 by tasks.registering(ditto.gradle.PinnedJavaCompile::class) {
    description = "Compiles src/java22 for Java 22 with the pinned Java."
    sources.from(fileTree("src/java22/java"))
    release.set(22)
    output.set(layout.buildDirectory.dir("classes/java/java22"))
    gradleUserHome.set(gradle.gradleUserHomeDir)
}

tasks.jar {
    manifest { attributes("Multi-Release" to "true") }
    into("META-INF/versions/22") { from(compileJava22) }
}

// The unit tests again on the pinned Java, against the jar, so its Java 22 classes are the ones tested.
val testOnPinnedJava by tasks.registering(ditto.gradle.PinnedJavaTest::class) {
    description = "Runs the unit tests on the pinned Java, against the multi-release jar."
    group = "verification"
    testClasses.from(sourceSets.test.map { it.output })
    classpath.from(tasks.jar, configurations.testRuntimeClasspath)
    gradleUserHome.set(gradle.gradleUserHomeDir)
}
tasks.check { dependsOn(testOnPinnedJava) }

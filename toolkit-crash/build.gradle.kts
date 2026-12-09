import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import org.jetbrains.kotlin.gradle.dsl.jvm.JvmTargetValidationMode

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
 * against Java 22's API alone.
 */
val java22 = sourceSets.create("java22")

tasks.named<KotlinJvmCompile>("compileJava22Kotlin") {
    kotlinJavaToolchain.jdk.use(ditto.gradle.PinnedJava.home(gradle.gradleUserHomeDir), JavaVersion.VERSION_25)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_22)
        freeCompilerArgs.add("-Xjdk-release=22")
    }
    // src/java22 holds no Java, so no Java target to match.
    jvmTargetValidationMode.set(JvmTargetValidationMode.IGNORE)
}

tasks.jar {
    manifest { attributes("Multi-Release" to "true") }
    into("META-INF/versions/22") {
        from(java22.output)
        exclude("META-INF/**")
    }
}

// The unit tests again on the pinned Java, against the jar, so its Java 22 classes are the ones tested.
val testOnPinnedJava by tasks.registering(Test::class) {
    description = "Runs the unit tests on the pinned Java, against the multi-release jar."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(tasks.jar) + tasks.test.get().classpath - sourceSets.main.get().output
    executable = ditto.gradle.PinnedJava.command(gradle.gradleUserHomeDir, "java").path
}
tasks.check { dependsOn(testOnPinnedJava) }

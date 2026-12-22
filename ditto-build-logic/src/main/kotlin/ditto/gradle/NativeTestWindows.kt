package ditto.gradle

import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

/** Makes a native test's program open its windows on [HeadlessDisplay]'s display, on Linux: Kotlin's task for it is no `ProcessForkOptions`. */
fun KotlinNativeTest.opensWindows() {
    val service = HeadlessDisplay.of(project.gradle)
    usesService(service)
    doFirst {
        val environment = HashMap<String, String>()
        HeadlessDisplay.into(service, environment)
        for ((name, value) in environment) (this as KotlinNativeTest).environment(name, value)
    }
}

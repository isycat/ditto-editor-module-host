package ditto.gradle

import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

/**
 * Makes a native test's program open its windows on a [HeadlessDisplay] of its own, on Linux: a display has one pointer,
 * which these tests move and hold, as the JVM's integration tests running beside them do theirs. Kotlin's task for it is
 * no `ProcessForkOptions`.
 */
fun KotlinNativeTest.opensWindows() {
    val service = HeadlessDisplay.own(this)
    usesService(service)
    doFirst {
        val environment = HashMap<String, String>()
        HeadlessDisplay.into(service, environment)
        for ((name, value) in environment) (this as KotlinNativeTest).environment(name, value)
    }
}

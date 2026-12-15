package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.file.ArchiveOperations
import org.jetbrains.kotlin.gradle.targets.js.ir.DefaultIncrementalSyncTask
import javax.inject.Inject

/**
 * Skia's wasm runtime (skiko.mjs, skiko.wasm and the modules beside them), which Compose's code imports in a browser: laid beside a module's
 * compiled wasm wherever Kotlin's browser tasks bundle it (its tests, its dev server), as the Compose Gradle plugin does
 * for a program's page, so a module drawing with Compose runs its tests in a browser.
 */
object WasmSkiko {
    /** Adds skiko [version]'s runtime to [project]'s wasm bundles. */
    fun add(project: Project, version: String) = with(project) {
        val runtime = configurations.create("wasmSkiko") {
            isCanBeConsumed = false
            isTransitive = false
        }
        // skiko's wasm library's runtime jar (skiko-js-wasm-runtime until 0.150).
        dependencies.add(runtime.name, "org.jetbrains.skiko:skiko-wasm-js:$version:skiko-runtime")
        // Unpacked through the build's archive service, not the project, which a configuration-cached build cannot keep.
        val archives = objects.newInstance(Archives::class.java).operations
        val files = files(runtime.elements.map { jars -> jars.map { archives.zipTree(it.asFile).matching { include("*.mjs", "*.wasm") } } })
        tasks.withType(DefaultIncrementalSyncTask::class.java).configureEach {
            if (name.startsWith("wasmJs") && "Executable" in name) from.from(files)
        }
    }

    internal abstract class Archives @Inject constructor(val operations: ArchiveOperations)
}

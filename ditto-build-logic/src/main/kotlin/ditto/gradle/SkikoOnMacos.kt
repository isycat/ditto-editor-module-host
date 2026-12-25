package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule

/**
 * compose-kmp's build of skiko (https://github.com/isycat/compose-kmp) for macOS' native programs, in the place of
 * JetBrains': its text shaping frees what it makes (EDITOR-67). Linux and Windows get theirs by com.isycat.compose's own
 * modules, with no rule. Those lead macOS to JetBrains' Compose, which names JetBrains' skiko, and a program holds one
 * skiko only. This can go once JetBrains' Shaper frees its iterators and handler too.
 */
object SkikoOnMacos {
    /** compose-kmp's build of skiko: `<skiko's version>-<REVISION>`. */
    const val REVISION = 4

    /** Adds the rule to [project]'s dependencies, once however many times it is asked (the root build and com.isycat.native). */
    fun apply(project: Project) {
        val extra = project.extensions.extraProperties
        if (extra.has(APPLIED)) return
        extra.set(APPLIED, true)
        project.dependencies.components.withModule("org.jetbrains.skiko:$MODULE", Ours::class.java)
    }

    private const val APPLIED = "ditto.skikoOnMacos"
    private const val MODULE = "skiko-macosarm64"

    /** Ours under the same library name. JetBrains' cinterop library stays beside it, which names the frameworks a program links. */
    @CacheableRule
    abstract class Ours : ComponentMetadataRule {
        override fun execute(context: ComponentMetadataContext) {
            val version = context.details.id.version
            context.details.withVariant("macosArm64ApiElements-published") {
                withFiles {
                    removeAllFiles()
                    addFile("$MODULE-$version-cinterop-skiko.klib")
                }
                withDependencies { add("com.isycat.compose:$MODULE:$version-$REVISION") }
            }
        }
    }
}

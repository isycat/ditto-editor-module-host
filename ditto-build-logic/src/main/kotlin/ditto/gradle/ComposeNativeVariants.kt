package ditto.gradle

import org.gradle.api.Project
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.attributes.Attribute
import javax.inject.Inject

/**
 * Compose for the native desktops Compose does not publish (Linux, Windows), as variants of Compose's own
 * modules: each module compose-kmp builds (https://github.com/isycat/compose-kmp) gets a linuxX64 variant whose one
 * dependency is that build's publication for the target, com.isycat.compose:<module>-linuxx64 at
 * `<Compose's version>-<REVISION>`. Compose's coordinates stay the
 * only ones a build names, so its common code sees one Compose on every target, and a target resolves Compose's own
 * libraries where they are published and ours where they are not.
 */
object ComposeNativeVariants {
    /** The modules compose-kmp builds, by Compose's group under org.jetbrains.compose. */
    val MODULES = mapOf(
        "ui-util" to "ui", "ui-geometry" to "ui", "ui-unit" to "ui", "ui-graphics" to "ui", "ui-text" to "ui",
        "ui-skiko" to "ui", "ui-backhandler" to "ui", "ui" to "ui", "animation-core" to "animation", "animation" to "animation",
        "foundation-layout" to "foundation", "foundation" to "foundation",
    )

    /** compose-kmp's build of each Compose release: its version is `<Compose's version>-<REVISION>`. */
    const val REVISION = 16

    /** compose-kmp's build of skiko: `<skiko's version>-<SKIKO_REVISION>`, raised apart from [REVISION]. */
    const val SKIKO_REVISION = 3

    /** Native targets compose-kmp publishes, by the name Kotlin gives their target attribute. */
    val TARGETS = mapOf("linuxX64" to "linux_x64", "mingwX64" to "mingw_x64")

    /** Adds the variants to [project]'s dependencies, once however many times it is asked (the root build and com.isycat.native). */
    fun apply(project: Project) {
        val extra = project.extensions.extraProperties
        if (extra.has(APPLIED)) return
        extra.set(APPLIED, true)
        val dependencies = project.dependencies
        for ((module, group) in MODULES) {
            dependencies.components.withModule("org.jetbrains.compose.$group:$module", Variants::class.java) { params(module) }
        }
        // Skia's Kotlin (skiko) has no Windows native build of JetBrains': compose-native builds it, as Compose's.
        dependencies.components.withModule("org.jetbrains.skiko:skiko", SkikoVariants::class.java)
        // Those JetBrains does publish are compose-kmp's too: its text shaping frees what it makes (EDITOR-67).
        for (target in listOfNotNull("linuxX64", "macosArm64".takeIf { System.getenv("JETBRAINS_SKIKO") == null })) {
            dependencies.components.withModule("org.jetbrains.skiko:skiko-${target.lowercase()}", SkikoInstead::class.java) { params(target) }
        }
    }

    private const val APPLIED = "ditto.composeNativeVariants"

    @CacheableRule
    abstract class Variants @Inject constructor(private val module: String) : ComponentMetadataRule {
        override fun execute(context: ComponentMetadataContext) {
            val version = context.details.id.version
            for ((target, konanTarget) in TARGETS) {
                context.details.addVariant("${target}ApiElements-published") {
                    attributes {
                        attribute(string("org.gradle.category"), "library")
                        attribute(string("org.gradle.jvm.environment"), "non-jvm")
                        attribute(string("org.gradle.usage"), "kotlin-api")
                        attribute(string("org.jetbrains.kotlin.platform.type"), "native")
                        attribute(string("org.jetbrains.kotlin.native.target"), konanTarget)
                    }
                    withDependencies { add("com.isycat.compose:$module-${target.lowercase()}:$version-$REVISION") }
                }
            }
        }

        private fun string(name: String) = Attribute.of(name, String::class.java)
    }

    /** skiko's mingwX64 variant: compose-native's build of it, com.isycat.compose:skiko-mingwx64 at `<skiko's version>-<SKIKO_REVISION>`. */
    @CacheableRule
    abstract class SkikoVariants : ComponentMetadataRule {
        override fun execute(context: ComponentMetadataContext) {
            val version = context.details.id.version
            context.details.addVariant("mingwX64ApiElements-published") {
                attributes {
                    attribute(string("org.gradle.category"), "library")
                    attribute(string("org.gradle.jvm.environment"), "non-jvm")
                    attribute(string("org.gradle.usage"), "kotlin-api")
                    attribute(string("org.jetbrains.kotlin.platform.type"), "native")
                    attribute(string("org.jetbrains.kotlin.native.target"), "mingw_x64")
                }
                withDependencies { add("com.isycat.compose:skiko-mingwx64:$version-$SKIKO_REVISION") }
            }
        }

        private fun string(name: String) = Attribute.of(name, String::class.java)
    }

    /**
     * compose-kmp's build of skiko in the place of the library JetBrains publishes for [target], under the same library
     * name. macOS keeps JetBrains' cinterop library beside it, which names the frameworks a program links. Linux has no
     * other file: its own pom, which no compiler reads, stands there, as Gradle keeps a variant's files where a rule
     * removes them and adds none.
     */
    @CacheableRule
    abstract class SkikoInstead @Inject constructor(private val target: String) : ComponentMetadataRule {
        override fun execute(context: ComponentMetadataContext) {
            val version = context.details.id.version
            val module = "skiko-${target.lowercase()}"
            context.details.withVariant("${target}ApiElements-published") {
                withFiles {
                    removeAllFiles()
                    addFile(if (target == "macosArm64") "$module-$version-cinterop-skiko.klib" else "$module-$version.pom")
                }
                withDependencies { add("com.isycat.compose:$module:$version-$SKIKO_REVISION") }
            }
        }
    }
}

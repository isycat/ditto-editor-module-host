// The build logic of the ditto modules (the editor module host and the toolkit it stands on), which a program's build
// logic takes too: the native plugin (Zig, Cargo, the Kotlin/Native and Android targets, the pinned toolchains) and the
// display builds open windows on. It goes with the host to its own repository (docs/ide-separation.md).
plugins {
    `kotlin-dsl`
    `maven-publish`
}

kotlin {
    jvmToolchain(21)
}

group = "com.isycat"
// The version the root build publishes with: the publish workflow passes it (-Pversion).
version = (findProperty("version") as String?)?.takeIf { it != "unspecified" } ?: "0.1.0-SNAPSHOT"

dependencies {
    // NativeTargets, which declares the Kotlin/Native targets of the modules that build for them.
    compileOnly(libs.kotlin.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("native") {
            id = "com.isycat.native"
            implementationClass = "ditto.gradle.NativePlugin"
        }
        // A program packaged as it ships: its jars for jpackage with their notices (packageJars), and through the
        // functions beside it, its single program (singleFileTask), its class cache (ClassArchive) and Linux front.
        register("packaging") {
            id = "com.isycat.packaging"
            implementationClass = "ditto.gradle.PackagingPlugin"
        }
    }
}

// Its version in its jar, which the packaging tool it runs is taken at (ditto.gradle.Packaging.VERSION).
tasks.jar { manifest { attributes("Implementation-Version" to project.version) } }

// Published beside the modules, so a program builds native code as they do: plugins { id("com.isycat.native") }.
publishing {
    repositories {
        fun isycat(id: String, address: String) = maven {
            name = id
            url = uri(address)
            credentials(HttpHeaderCredentials::class) {
                name = "Authorization"
                value = "Bearer " + System.getenv("ISYCAT_REPO_MASTER_TOKEN").orEmpty()
            }
            authentication { create<HttpHeaderAuthentication>("header") }
        }
        isycat("isycat", "https://repo.isycat.com")
        isycat("isycatPrivate", "https://repo.isycat.com/private")
        // Staged beside the modules' (the root's build/stage): everything is built and checked there before any upload.
        maven {
            name = "stage"
            url = rootProject.layout.projectDirectory.dir("../build/stage").asFile.toURI()
        }
    }
}

/** Its publications (the plugins' jar and their markers), as group:artifact:version, for the publish's checks. */
tasks.register("publicationManifest") {
    description = "Writes ../build/publication-manifest-build-logic.txt: the publications a publish uploads."
    group = "publishing"
    val coordinates = provider { publishing.publications.withType<MavenPublication>().map { "${it.groupId}:${it.artifactId}:${it.version}" } }
    val manifest = layout.projectDirectory.file("../build/publication-manifest-build-logic.txt")
    outputs.file(manifest)
    doLast { manifest.asFile.apply { parentFile.mkdirs() }.writeText(coordinates.get().distinct().sorted().joinToString("\n", postfix = "\n")) }
}

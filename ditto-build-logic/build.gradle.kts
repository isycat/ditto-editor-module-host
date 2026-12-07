// The build logic of the ditto modules (the editor module host and the toolkit it stands on), which moonshine's build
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
    }
}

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
    }
}

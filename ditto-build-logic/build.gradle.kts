// The build logic of the ditto modules (the editor module host and the toolkit it stands on), which moonshine's build
// logic takes too: the native plugin (Zig, Cargo, the Kotlin/Native and Android targets, the pinned toolchains) and the
// display builds open windows on. It goes with the host to its own repository (docs/ide-separation.md).
plugins {
    `kotlin-dsl`
}

kotlin {
    jvmToolchain(21)
}

group = "ditto"

dependencies {
    // NativeTargets, which declares the Kotlin/Native targets of the modules that build for them.
    compileOnly(libs.kotlin.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("native") {
            id = "ditto.native"
            implementationClass = "ditto.gradle.NativePlugin"
        }
    }
}

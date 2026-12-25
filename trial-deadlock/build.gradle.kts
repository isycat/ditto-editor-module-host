// Trial only (EDITOR-95), not for dev: forces the deadlock of Kotlin's finalizer thread. On Windows it is linked with the host, and calls nothing of it.
plugins { kotlin("multiplatform") }

kotlin {
    jvmToolchain(21)
    for (target in listOf(linuxX64(), mingwX64(), macosArm64())) target.binaries.executable { baseName = "deadlock" }
    sourceSets { getByName("mingwX64Main").dependencies { implementation(project(":editor-module-host")) } }
}

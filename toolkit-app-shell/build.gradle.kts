// What every program with documents of its own shares, the editor's apps and the IDE alike, with no engine
// in it: its tabs over its windows and the question before unsaved work is lost (OpenDocuments, SavePrompt), its
// window title (windowTitle), every job running in one list with progress and Cancel (jobs.Jobs, jobs.JobsSign), and the offer, as it starts, to open its own files when they are double-clicked (FileTypesOffer, FileTypesBar),
// which toolkit-shell's FileAssociations carries out.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

// Keys, their chords and the keymap are common code (docs/multiplatform.md, landing 1); the windows, pages and files
// of a desktop program are the JVM's.
kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-kmp's.
    macosArm64()
    linuxX64()
    mingwX64()

    // The desktops (the JVM's and the native ones) share the jobs list, which a page has not: a program closing waits
    // for its jobs to stop (Jobs.stop).
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("native") {
                    withMacosArm64()
                    withLinuxX64()
                    withMingwX64()
                }
            }
        }
    }

    sourceSets {
        getByName("desktopMain").dependencies {
            implementation(libs.atomicfu)
        }
        commonMain.dependencies {
            // The widgets' models every program shares: its tab windows.
            api(project(":toolkit-widgets"))
            api(project(":toolkit-text"))
            // The preferences every program shares: the keymap file, the interface settings and saving without being asked.
            api(project(":toolkit-files"))
            // Keys, their chords and the keymap.
            api(project(":toolkit-model"))
            // The kinds of file a program opens, which the offer to open them names (FileTypesOffer).
            api(project(":toolkit-shell"))
            api(libs.compose.kmp.ui)
            // GitHub's list of a program's releases, and a release's signed manifest (update.Updates).
            implementation(libs.kotlinx.serialization.json)
        }
        getByName("desktopTest").dependencies {
            implementation(kotlin("test"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain.dependencies {
            api(project(":toolkit-ui"))
            implementation(libs.compose.foundation)
            implementation(libs.kotlinx.coroutines.swing)
        }
        jvmTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
            // Releases signed as a program's are (UpdatesTest).
            implementation(project(":toolkit-package"))
            // The jobs list driven headless, as a person clicks it (JobsListTest).
            implementation(libs.compose.ui.test)
            for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) runtimeOnly(skiko)
        }
    }
}

// Skia's wasm runtime beside the browser tests' bundle.
ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())

tasks.withType<Test>().configureEach {
    // Where JobsTest keeps the pictures it draws for a person to look at: -Ptoolkit.jobs.pictures=<dir>.
    providers.gradleProperty("toolkit.jobs.pictures").orNull?.let { systemProperty("toolkit.jobs.pictures", it) }
}

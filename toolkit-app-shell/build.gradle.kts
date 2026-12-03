// What every program with documents of its own shares, the editor's apps and the IDE alike, with no engine
// in it: its tabs over its windows and the question before unsaved work is lost (OpenDocuments, SavePrompt), its
// window title (windowTitle), every job running in one list with progress and Cancel (jobs.Jobs, jobs.JobsSign), and the offer, as it starts, to open its own files when they are double-clicked (FileTypesOffer, FileTypesBar),
// which toolkit-shell's FileAssociations carries out.
plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":toolkit-ui"))
    api(project(":toolkit-shell"))
    // The preferences every program shares: the keymap file and the interface settings.
    api(project(":toolkit-files"))
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    // The jobs list driven headless, as a person clicks it (JobsListTest).
    testImplementation(libs.compose.ui.test)
    for (skiko in listOf(libs.skiko.windows, libs.skiko.linux, libs.skiko.macos.x64, libs.skiko.macos.arm64)) testRuntimeOnly(skiko)
}

tasks.withType<Test>().configureEach {
    // Where JobsTest keeps the pictures it draws for a person to look at: -Pmoonshine.jobs.pictures=<dir>.
    providers.gradleProperty("moonshine.jobs.pictures").orNull?.let { systemProperty("moonshine.jobs.pictures", it) }
}

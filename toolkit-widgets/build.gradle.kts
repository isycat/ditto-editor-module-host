// The widgets, for every platform its interface draws on: the theme, fields, dials, buttons, menus and icons,
// and the undo stack. What differs by platform (where a tip or popup shows) is the platform's: toolkit-ui gives the
// desktop's, as windows of their own; a browser page draws them as layers of its one canvas (WidgetPlatform).
plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
}

kotlin {
    jvmToolchain(21)
    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    // Native desktops: macOS on Compose's own publication, Linux and Windows on compose-native's (ditto.gradle.ComposeNativeVariants).
    macosArm64()
    linuxX64 {
        // Enchant or Hunspell, loaded as the program runs, for the system's spell checking (SystemSpell.linux).
        compilations.getByName("main").cinterops { create("linuxSpell") { definitionFile.set(file("src/nativeInterop/cinterop/linuxSpell.def")) } }
    }
    mingwX64 {
        // The Windows Spell Checking API, for the system's spell checking (SystemSpell.mingw).
        compilations.getByName("main").cinterops { create("windowsSpell") { definitionFile.set(file("src/nativeInterop/cinterop/windowsSpell.def")) } }
    }
    // The desktops (the JVM's and the native ones) share what a page has not, as the system's clipboard read at once
    // (SystemClipboard). Linux and Windows on compose-native's window, which reads the wheel itself (DesktopNativeWheel).
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("desktop") {
                withJvm()
                group("native") {
                    group("composeNative") {
                        withLinuxX64()
                        withMingwX64()
                    }
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.compose.foundation:foundation:${libs.versions.compose.get()}")
            // Every text the widgets show is translatable, and every program on them shares one current language (loc).
            api(project(":toolkit-text"))
            // Undo, which the widgets' edits are steps of.
            api(project(":toolkit-model"))
            // What the file panels show of a directory is kept as preferences and read from git's ignore files (FileVisibility).
            api(project(":toolkit-files"))
            // What a bug report holds and what files one, which the F12 card (BugReportLayer) fills in.
            api(project(":toolkit-bugs"))
            // Compose's prefetch run in the frame scheduler's time between frames (IdlePrefetch).
            api(project(":toolkit-frames"))
            // The spell checking's locks, which views' checks away from the frame threads share (SpellSession).
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // The views another graphics API draws, which the native window shows (SharedView).
        getByName("composeNativeMain").dependencies {
            api(project(":toolkit-pictures"))
        }
        // Skia's native code, for the tests that set text as the desktop does.
        jvmTest.dependencies {
            // The bug report's card driven headless, keys and drags as a person gives them, its work on AWT's thread (BugReportLayerTest).
            implementation(libs.compose.ui.test)
            implementation(libs.kotlinx.coroutines.swing)
            runtimeOnly(libs.skiko.windows)
            runtimeOnly(libs.skiko.linux)
            runtimeOnly(libs.skiko.macos.x64)
            runtimeOnly(libs.skiko.macos.arm64)
        }
    }
}

// Skia's wasm runtime beside the browser tests' bundle, which the widgets' code imports there.
ditto.gradle.WasmSkiko.add(project, libs.versions.skiko.get())

/**
 * What a page drawn with the widgets fetches from beside it (toolkit.ui.PageFonts): the interface's fonts and the signs
 * they lack, with their licences, published beside the wasm library as its `page` jar
 * (`com.isycat:toolkit-widgets-wasm-js:<version>:page`), which a program's page build unpacks beside its page.
 */
val page by tasks.registering(Jar::class) {
    archiveClassifier.set("page")
    from("src/web")
    from("src/commonMain/resources") { include("fonts/**") }
}

/** The runner a program checks its page's scrolling with (scroll.cjs), as the wasm library's `page-check` jar: apart from [page], as no page ships it. */
val pageCheck by tasks.registering(Jar::class) {
    archiveClassifier.set("page-check")
    from("src/runner")
}

publishing.publications.withType<MavenPublication>().matching { it.name == "wasmJs" }.configureEach {
    artifact(page)
    artifact(pageCheck)
}

tasks.withType<Test>().configureEach {
    // The jars a page's build takes, which PageJarTest opens.
    for ((property, jar) in mapOf("toolkit.page" to page, "toolkit.pageCheck" to pageCheck)) {
        val file = jar.flatMap { it.archiveFile }
        inputs.file(file).withPropertyName(property).withPathSensitivity(PathSensitivity.NONE)
        jvmArgumentProviders += CommandLineArgumentProvider { listOf("-D$property=${file.get().asFile.absolutePath}") }
    }
    // Windows the tests open stand off every screen: a test never shows anything on the screen of whoever uses the machine.
    systemProperty("toolkit.offScreen", "true")
    // Where MarkupUiTest keeps the pictures it draws for a person to look at: -Ptoolkit.markup.pictures=<dir>.
    providers.gradleProperty("toolkit.markup.pictures").orNull?.let { systemProperty("toolkit.markup.pictures", it) }
}

// Windows (DirectWrite) draws a few hinted letters an antialiasing step otherwise until a program on the machine has drawn
// them at that size, which can change between the two pictures a test compares (GitHub's runner, 12-23). So there these
// tests draw once in a program of their own first. That run only draws: what they check is checked by jvmTest, which has
// every one of them, so a difference in it fails nothing here.
val lettersDrawnBefore by tasks.registering(Test::class) {
    description = "Draws the compared pictures once, so that jvmTest is not the first to draw their letters on this Windows."
    val test = kotlin.jvm().compilations["test"]
    testClassesDirs = test.output.classesDirs
    classpath = files(test.output.allOutputs, test.runtimeDependencyFiles)
    filter { for (name in listOf("FieldRowDrawnTest", "NumberFieldDrawnTest", "IconsDrawnTest")) includeTestsMatching("toolkit.ui.$name") }
    ignoreFailures = true
    onlyIf("Windows' letters are compared") { System.getProperty("os.name").startsWith("Windows") }
    // Kept on the machine, not in the build: another machine's run is no help.
    outputs.cacheIf("it is about this machine") { false }
}
tasks.matching { it.name == "jvmTest" }.configureEach { dependsOn(lettersDrawnBefore) }

// compose-native publishes each native desktop's library alone: Compose's common metadata stays JetBrains', which has no
// Linux or Windows window. So the code shared by Linux and Windows on compose-native's window (composeNativeMain)
// compiles into each system's library, as compose-native's own shared code does, never as metadata of its own.
tasks.matching { it.name == "compileComposeNativeMainKotlinMetadata" }.configureEach { enabled = false }

/**
 * Writes Icons.named, each icon by its name in Icons.kt (`Cloud` for Icons.Cloud), for a program that names an icon in
 * text, as an engine plugin knowing no Compose does: read from the declarations themselves, so the names never fall
 * out of step with the icons, and found with no reflection, which native and the page have none of.
 */
abstract class IconNames : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val icons: RegularFileProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun write() {
        val names = Regex("^    val ([A-Z][A-Za-z0-9]*) =", RegexOption.MULTILINE).findAll(icons.get().asFile.readText()).map { it.groupValues[1] }.toList()
        val file = output.get().asFile.resolve("toolkit/ui/IconNames.kt")
        file.parentFile.mkdirs()
        file.writeText(buildString {
            append("// Written by toolkit-widgets' iconNames task from Icons.kt.\npackage toolkit.ui\n\n")
            append("import androidx.compose.ui.graphics.vector.ImageVector\n\n")
            append("private val iconsByName: Map<String, ImageVector> by lazy {\n    mapOf(\n")
            for (name in names) append("        \"").append(name).append("\" to Icons.").append(name).append(",\n")
            append("    )\n}\n\n")
            append("/** The icon called [name] in [Icons] (`Cloud` for [Icons.Cloud]), or null for a name it has none of. */\n")
            append("fun Icons.named(name: String): ImageVector? = iconsByName[name]\n")
        })
    }
}

val iconNames by tasks.registering(IconNames::class) {
    icons.set(layout.projectDirectory.file("src/commonMain/kotlin/toolkit/ui/Icons.kt"))
    output.set(layout.buildDirectory.dir("generated/iconNames"))
}
kotlin.sourceSets.commonMain { kotlin.srcDir(iconNames.flatMap { it.output }) }

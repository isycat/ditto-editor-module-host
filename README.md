# editor-module-host

A desktop host for editor programs made of modules, in Kotlin with Compose: documents and their tabs, saving, undo,
crash copies, docked panels, keys the person can change, Preferences, the menu and quick search. dittoCODE and
dittoCAD run on it. A program is a list of modules; a module adds file types, panels, commands and keys.

Two ways to take it:

| Artifact | What it is | Take it when |
| --- | --- | --- |
| `com.isycat:editor-module-frame` | The host with its standard look: the window, its title bar with the menu and tabs, undo buttons, docked panels, the Preferences and shortcuts windows. | You want a program that looks like dittoCODE with no interface work of your own. |
| `com.isycat:editor-module-host` | The core alone, with no look: documents, tabs as state, saving, undo, docks' layout, keys and commands. | You draw the title bar, tabs and undo your own way. |

Both bring `editor-module-api-ui` (what a module is written against: what it draws, over `editor-module-api`, what it
declares) and the toolkit they stand on (`toolkit-*`). A part of a module that runs in another runtime builds on
`editor-module-api` alone, which builds for every target (docs/module-api-split.md).

## 1. The dependency

The artifacts are on https://repo.isycat.com. In `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        maven("https://repo.isycat.com") { content { includeGroupAndSubgroups("com.isycat") } }
        // Compose's AndroidX libraries are on Google's repository only.
        google()
        mavenCentral()
    }
}
```

In the program's `build.gradle.kts` (Kotlin 2.3 with its Compose plugin, Java 21):

```kotlin
plugins {
    kotlin("jvm") version "2.3.20"
    kotlin("plugin.compose") version "2.3.20"
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    // The host with its standard look; or com.isycat:editor-module-host for the core alone.
    implementation("com.isycat:editor-module-frame:<version>")
    // Skia's native code for the systems the program runs on.
    runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-linux-x64:0.150.2")
    runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-windows-x64:0.150.2")
    runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-macos-arm64:0.150.2")
}

application {
    mainClass.set("notes.MainKt")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
```

The versions are the tags of this repository (`release-x.y.z`); see [Publishing](#publishing).

### One number for all of it

`com.isycat:ditto-versions` is the host's list of versions, a Gradle version catalog: every module of the host, compose-lib,
Compose and Skia, each at the version this host was built and tested on. A program names the host's version once, in
`settings.gradle.kts`, and raising it raises the rest:

```kotlin
dependencyResolutionManagement {
    // repositories { … } as above
    versionCatalogs {
        create("host") { from("com.isycat:ditto-versions:<version>") }
    }
}
```

```kotlin
plugins {
    // For native programs; pluginManagement needs repo.isycat.com too.
    alias(host.plugins.isycat.native)
}

dependencies {
    implementation(host.editor.module.frame)
    // Only where the program calls it itself; the host brings it anyway.
    implementation(host.compose.lib.ditto)
    // compose-lib's general module (Java and the browser), which the host only gives the version of.
    implementation(host.compose.lib)
    runtimeOnly(host.skiko.linux.x64)
}
```

A version alone is `host.versions.host`, `host.versions.compose.lib`, `host.versions.skiko` and so on. The list's name, `host`
here, is the program's choice, beside its own `libs`.

A program can still take another version of one thing, by its name in the list, and takes the line out again once the host
brings it:

```kotlin
create("host") {
    from("com.isycat:ditto-versions:<version>")
    version("compose-lib", "<newer version>")
}
```

The higher version wins, so an older one than the host's own changes nothing. With a newer one the host runs on parts it was
not tested on: raise the host's version instead wherever it has what is needed.

### compose-lib comes with the host

Without the list, name compose-lib with no version (`com.isycat.compose:compose-lib-ditto`): the host gives it. Leave out a
submodule or a build of compose-lib beside it.

### Git and GitHub

A program that keeps its projects in git or on GitHub names one module more, with no version: `com.isycat:ditto-components-github`
([docs/github-module.md](docs/github-module.md)).

## 2. A module

A module is a class implementing `EditorExtension`. This one opens `.note` files, each a line of text, edited a word
at a time with undo:

```kotlin
package notes

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.TextSnapshot
import toolkit.ui.Label
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack
import toolkit.files.FilePath

class NoteModule : EditorExtension {
    override val id = "notes"
    override val name = "Notes"
    // The module API it was built against, which the host checks before it installs it.
    override val apiVersion = EditorModuleApi.VERSION

    // What the module adds to the program: here one file type.
    override fun install(host: EditorExtensionHost) = host.files(NoteType)

    object NoteType : FileDocumentType {
        override val id = "notes.note"
        override val name = "notes"
        override val icon = toolkit.ui.Icons.File
        override val extensions = listOf("note")

        // Files are read through the context's store: the computer's on the desktop, the origin's in a browser.
        override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument =
            Note(context, file, context.files.read(file).decodeToString(), untitled = false)
        override fun new(context: DocumentContext): EditorDocument =
            Note(context, (context.workspace ?: FilePath.of("/")).resolve("Untitled.note"), "", untitled = true)
        override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument =
            Note(context, file ?: copy.sibling("Recovered.note"), context.files.read(copy).decodeToString(), untitled = true)
    }

    class Note(private val context: DocumentContext, file: FilePath, text: String, untitled: Boolean) : EditorDocument {
        override var file: FilePath by mutableStateOf(file)
            private set
        override var untitled by mutableStateOf(untitled)
            private set
        override val title: String get() = file.name
        override val undo = UndoStack()
        var text by mutableStateOf(text)
            private set
        private var saved by mutableStateOf(text)
        override val dirty: Boolean get() = text != saved

        // Each edit is one undo step.
        fun add(word: String) {
            val before = text
            undo.perform(object : Edit {
                override val name = "Add $word"
                override fun apply() { text = "$before $word".trim() }
                override fun revert() { text = before }
            })
        }

        // What Save and Save as write, taken on the interface's thread and written off it by the host. A document
        // that writes its own file returns null here and saves in saveAndWait() instead.
        override fun snapshot(): DocumentSnapshot {
            val taken = text
            return TextSnapshot(taken) { to ->
                file = to
                untitled = false
                saved = taken
            }
        }

        @Composable
        override fun Content(modifier: Modifier) {
            Column(modifier) { Label(text) }
        }
    }
}
```

`EditorExtensionHost` offers the rest a module can add: panels, commands and their keys, Preferences pages, menu
entries, quick search entries and the items of the window's bar. Modules can also be found on the class path:
list the class in `META-INF/services/com.isycat.editormodule.extension.EditorExtension`.

## 3. A standalone program, with the standard look

```kotlin
package notes

import com.isycat.editormodule.frame.runEditor
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.ProgramAbout
import toolkit.files.Product

fun main(args: Array<String>) {
    // The program family, first thing: it names the directory the person's choices are kept in (~/.notes), and the
    // program's ids where the system reads them (file associations, the taskbar). A launcher can pass it instead:
    // -Dtoolkit.product=notes -Dtoolkit.company=<maker>.
    Product.start("notes", "isycat")
    runEditor(
        EditorProgram(
            // Kept in ~/.notes/notes: the person's keys, window, files opened lately, crash copies.
            id = "notes",
            name = "Notes",
            // Its About, and what its start page says it is for.
            about = ProgramAbout("Keeps short notes beside your work.", version = "1.0"),
        ),
        args,
        modules = listOf(NoteModule()),
    )
}
```

With no document open it shows `HostStart`: the program's mark, name and line, how to begin, and what was opened lately.
A program with pictures of its recent documents, presets or cards of its own passes them in
`start = { state -> HostStart(state, program, recent = …, presets = …) }`, or draws a page of its own there.

A program with an action bar gives a piece of it as `EditorProgram.actionBar`: the first time it opens it asks whether
the person wants the bar's tools alone or buttons for hide, isolate and delete too, and `state.settings.actionBar` says
which. A panel's own entries in its heading's menu are its `commands`, unless it says others in `headingMenu`.
Its heading names the thing it shows where it says one (`namedThing`), with buttons (`headingActions`) and tabs of further
things (`heldThings`).

Unsaved work is kept every minute, and as an error in the interface ends the program: the next start offers it back. A
program with a window of its own asks for the latter itself, by calling `documents.keepAfterFailure()` in a `runBlocking`:
in Java in `runApplication`'s `onFailure`, which runs before the windows go, after writing its crash report; natively in
its `OwnWindow.onFailure`, which `runWindow` calls once the report is written. It has 10 seconds; then the program ends
all the same.

Whatever ends the program is kept in a crash report (`~/.notes/crashes/notes`), which its next start shows. Each time, the
notice asks whether to submit it to dittoSPACE, through the browser as feedback (F12, F8 in a page) goes, with people's names taken out
of the paths in it. `EditorProgram.reportsTo` names the dittoSPACE project where it is not the program's `id`. A program
with a `main` of its own calls `catchCrashes(program)` first thing. A native program with a window of its own
(`runWindow`) calls `catchCrashes(id)` first and `crashesEnded()` once the window closed, and draws
`rememberWindowReports()` over its content, which has the notice and F12 as `runEditor`'s window does.

`runEditor` opens the files given on the command line, runs until the last window closes and ends the process.
`--off-screen` runs it where no one sees it and it takes no input (a check, a test); `--quit-after <seconds>` ends it;
`--timed` says how long after the process started its window composed its first frame. This program, whole, is
`editor-module-desktop-app` (`./gradlew :editor-module-desktop-app:runJvm`).

## 4. The core alone, drawn your own way

With `editor-module-host` only, the program makes `HostDocuments` and draws what it wants of it. The documents, the
one in front, undo, saving and the keys stay the host's:

```kotlin
package notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window
import com.isycat.editormodule.Command
import com.isycat.editormodule.Log
import com.isycat.editormodule.host.HostDialogs
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.perform
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import java.nio.file.Path

fun main(args: Array<String>) {
    toolkit.files.Product.start("notes", "isycat")
    toolkit.ui.host.runApplication { NotesWindow(args) }
}

@androidx.compose.runtime.Composable
fun androidx.compose.ui.window.ApplicationScope.NotesWindow(args: Array<String>) {
    val scope = rememberCoroutineScope()
    val documents = remember {
        HostDocuments("Notes", HostExtensions.of(listOf(NoteModule())), Log(), MyDialogs, scope, onQuit = ::exitApplication)
            .also { documents -> args.map(Path::of).forEach(documents::open) }
    }
    Window(onCloseRequest = ::exitApplication, title = documents.front?.title ?: "Notes") {
        EditorTheme {
            Column {
                Row {
                    for (document in documents.documents) Label("[${document.title}]", Modifier.clickable { documents.show(document) })
                    Label("Undo", Modifier.clickable { perform(documents, Command.UNDO) })
                }
                documents.front?.Content(Modifier)
            }
        }
    }
}

/** Where the person picks a file to open or save to: the program's own dialogs. */
object MyDialogs : HostDialogs {
    override suspend fun openFile(title: String, directory: Path?, patterns: List<String>, description: String): Path? = null
    override suspend fun saveFile(title: String, suggested: Path, patterns: List<String>, description: String): Path? = null
}
```

`hostKey`, `hostMenu`, `documentMenu`, `hostSearchables` and `hostTitle` (in `com.isycat.editormodule.host`) give the
standard key handling, menus, quick search entries and title to a program drawing its own.

## Building this repository

`./gradlew build` compiles every module and runs the unit tests; `./gradlew integrationTest` runs the tests that open
windows (on Linux on a display of their own). `./gradlew publishToMavenLocal` puts the artifacts in `~/.m2` for a program
built against a checkout. Native code (the crash handler, the single-file launcher) is built with a pinned Zig that the
build downloads itself. Java 21.

## Publishing

`.github/workflows/publish.yml` publishes every module to https://repo.isycat.com; nothing is published from a
person's computer or a cloud container.

- Every push to `dev` publishes the snapshot of `version=` in `gradle.properties` (`0.34.0-SNAPSHOT`), over the last one.
- Pushing the tag `release-<version>` publishes that version, whatever the file says. The same can be done by hand
  (Actions, Publish, Run workflow) with a version, optionally the commit, and public or private
  (https://repo.isycat.com/private, which needs the token to read).
- After a release the workflow moves `version=` past it on `dev`.
- By hand with `github_for_host`, only the GitHub modules and the list of versions, as a fix for a host already published
  ([docs/github-module.md](docs/github-module.md)).

A published release is never replaced or deleted.

Each published module's public API, as programs compile against it, is recorded in its `api/` directory (Kotlin's ABI
validation: the JVM's classes in `<module>.api`, every native and wasm target's in `<module>.klib.api`). `./gradlew check`
(in `build`, so in CI) fails where the API changed and the record did not. A change that removes or alters what a
program built on the last release calls is then deliberate: `./gradlew updateKotlinAbi` rewrites the records, the next
release raises the minor version (0.x: 0.8.0 to 0.9.0), and programs built on both this and a library built on the old
release (dittoCODE's `ditto-ide` in a program that embeds it) take the new versions together.

It authenticates with the repository secret `ISYCAT_REPO_MASTER_TOKEN`.

A publish is all or nothing: the Gradle plugin `com.isycat.enhanced-maven-publish` checks every package before the first
byte is sent, uploads them together, and reads them back. If an upload breaks off, no build can use the version, and
publishing again completes it. A release that lacks a target or a kind of file the last one had fails.

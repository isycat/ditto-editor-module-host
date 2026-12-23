# The host on every platform (IDE-62, IDE-63)

12-08: the host and the frame are multiplatform, and dittoCAD runs in the browser (wasm). Editor modules
can be JVM, native or multiplatform, and every host app takes any of them. This file is the plan and its decisions.

## Where it stands (12-08)

`toolkit-text` and `toolkit-widgets` build for `jvm()` and `wasmJs`. Everything else is JVM-only:

- `editor-module-api` puts `java.nio.file.Path` in its types (`EditorDocument.file`, `DocumentContext.open`,
  `DocumentSnapshot.write`) and AWT in drag and drop and icons.
- `toolkit-app-shell` key chords are AWT key codes (`KeyChord(key: Int)`), and the keymap is read from files with `java.nio`.
- `toolkit-ui` holds the widgets the modules draw with (Theme, Label, Icons, MenuItem, PopupMenu, Splitter...) in the
  same module as the window hosting (AWT, LWJGL, title bars, native dialogs). 64 of its 74 files touch the JVM.
- `toolkit-files` (Preferences, AtomicFiles, Product) is `java.nio`.

## Decisions

1. **Files in the API are the toolkit's own `toolkit.files.FilePath`**, a value type over a normalised `/`-separated
   address (name, parent, resolve, extension), with `FileStore`, a `suspend` interface (read, write whole and
   atomically, list, exists, changes). The JVM store is `java.nio`; the browser's is the File System Access API, or
   the origin's private file system where that is missing. JVM code converts with `Path.filePath` / `FilePath.path`.
   Not kotlinx-io: its `FileSystem` cannot be implemented outside it and has no browser store.
   File work is `suspend` because every browser file call is asynchronous.
2. **Keys are the toolkit's own codes.** `KeyChord` keeps an `Int`, now from `toolkit.appshell.keys.KeyCodes` (the
   AWT values, so keymap files stay as they are), with each target mapping its events to them (AWT `VK_*` on the JVM,
   `KeyboardEvent.code` in the browser).
3. **Widgets and window hosting split.** Everything a module draws with moves to `toolkit-widgets` `commonMain`.
   `toolkit-ui` keeps only window hosting on the desktop (AWT, LWJGL, WGL/EGL/Metal, title bars, native dialogs) and
   stays JVM. In the browser the frame draws into one canvas (`ComposeViewport`).
4. **The host provides seams, the API declares them.** Dialogs (open, save, message), clipboard, drag and drop,
   preferences and opening outside programs are interfaces in `editor-module-api` `commonMain`. The frame implements
   them for each target: desktop through `toolkit-ui`/`toolkit-shell`, the browser through its own APIs.
5. **Preferences** keep their text format; on the desktop in `~/.<product>`, in the browser in the origin's storage.
6. **Native (IDE-63/64).** The module API is common code, so a module is written once for whichever targets it
   chooses. How a host finds one is its target's: on the JVM, `ServiceLoader` (`META-INF/services/
   com.isycat.editormodule.extension.EditorExtension`); on native and wasm, the program's own build links the module in
   and its `main` passes it to the host (Kotlin/Native and wasm have no class loading, and nothing is found by
   reflection). Compose's UI is published for macOS alone among native desktops, so the Compose modules
   (`toolkit-widgets`, `toolkit-app-shell`, `editor-module-api`, `editor-module-host`, `editor-module-sample`) add
   `macosArm64`; `toolkit-text`, `toolkit-files` and `toolkit-shell` also build for `linuxX64` and `mingwX64`. A native
   host is `NativeHost`: files through `toolkit.files.NativeFileStore` (POSIX, Windows' wide calls), the file manager
   and documents directory through `toolkit.shell.Outside` (Finder, a Linux desktop's FileManager1 over D-Bus,
   Explorer). Native programs on Linux and Windows wait for a drawing path there: IDE-64's design.

   Checked by tests in `editor-module-host`: a `commonMain`-only module (`CommonModuleTest`, every target), a JVM-only
   module found by `ServiceLoader` (`JvmModuleTest`) and a native-only module on C stdio (`NativeModuleTest`, run on
   the macOS CI runner) each open, edit, save and close a document in a host.

## API changes for consumers (landing 4, host 0.4.0)

What a JVM module or host moving from 0.3 changes:

- `java.nio.file.Path` in the API is `toolkit.files.FilePath`: `EditorDocument.file`, `DocumentContext.workspace`,
  `open`/`preview`/`keep`, `CodeLocation.file`, `FileDocumentType.open`/`recover`, `DocumentSnapshot.write`/`savedAs`.
  On the JVM, `path.filePath` and `filePath.path` convert.
- `FileDocumentType.open` and `recover` are `suspend` (the host calls them off the interface's thread, as before).
- `DocumentSnapshot.write(file)` is `suspend fun write(files: FileStore, file: FilePath)`.
- `DocumentContext` has `files` (default: the platform's own) and `scope` (no default: work that waits, cancelled as the
  context closes); `runs(action, java.awt.event.KeyEvent)` is `runs(action, KeyChord)`.
- `Log.Entry.time` is milliseconds since 1970; `Log` takes a `LogWriter` (a `LogFile` is one).
- Keys: `KeyChord.of(awtEvent)`, `chord.matches(awtEvent)`, `keymap.command(awtEvent)`, `keymap.action(awtEvent, ...)` and
  `keymap.learnHeld(SystemKeys)` are JVM extensions in `toolkit.appshell.keys`: import them. `Key.code` gives a Compose
  key's code on every platform.
- `PreferencesPage` is in common code (same package).

What landing 5 (host core multiplatform) changes for a program on the host:

- `HostDocuments` takes and gives `FilePath`: `open`, `preview`, `keep`, `openDirectory`, `openDropped`, `reveal`,
  `workspace`, `recent`, `recentDirectories`, `directoryOf`, and `HostDialogs`' three choices. `opensOn` is now
  `platform: HostPlatform` (default `systemHost`: `DesktopHost` on the JVM, `BrowserHost` in a browser); a test that ran it
  on `Dispatchers.Unconfined` passes `platform = DesktopHost(Dispatchers.Unconfined)`.
- `HostDocuments.fileTypes` is gone: `HostWindows(..., fileTypes = offer)` (and `HostScreen`) take the offer.
- `recovery` is a `DocumentRecovery`; `HostRecovery` (JVM) is one. `hostTitle` and `recentDirectories` take `FilePath`.
- `hostKey`, `hostKeys` and `swallowsChordSpace` (AWT) are JVM-only, same package.
- `InterfaceSettings`, `PersonKeymap`, `localSearchables`, `chordOf(KeyEvent)` and `toolkit.ui.AutoSave` are common code in
  `toolkit-app-shell` (same packages); `InterfaceRows` and `LanguageDropdown` stay JVM.
- `toolkit.files.shown` writes a `FilePath` as the platform shows paths (`C:\w\a.note` on Windows).
- The test module `NoteModule` is `com.isycat.editormodule.sample.NoteModule` in `editor-module-sample` (not published).

Landing 6 (frame multiplatform) changes nothing a JVM program calls: the docks, the console and history panels and the
window's body (`HostEffects`, `HostBarActions`, `HostBody`, `TabWithMenu`) are common, `hostChord` is the common form of
`hostKey`, and `SavePromptBody` is the save prompt's content. A page runs a program with `runBrowserEditor(program,
modules)` (or composes `BrowserEditor`), its questions of where to open and save asked in the page (`BrowserDialogs`).
A directory of the computer is worked in where it is, at `/computer/<name>` in the page's files (`ComputerDirectories`,
mounted by `BrowserHost.mount`), in the browsers that let a page write to one (Chrome, Edge); elsewhere the frame copies
it to `/<name> (copy)` and says so. The browser asks the person again in a later visit, from the click that opens or
saves (`HostPlatform.allow`).
`editor-module-browser-app` is the minimal page, not published; CI keeps its pictures (artifact `browser-host-pictures`).

## Landings

Each landing keeps every JVM consumer working and is published as a host version. The
API change (landing 4) is one minor version, with every consumer moved in the same step.

1. `toolkit-app-shell` keys to `commonMain` (`KeyCodes`, `KeyChord`, `Keymap`, `KeyDeclaration`, commands); AWT
   mapping in `jvmMain`. Module becomes multiplatform (jvm + wasmJs).
2. `toolkit-files`: `FilePath`, `FileStore`, `Preferences` in `commonMain`; nio store in `jvmMain`; browser store in
   `wasmJsMain`.
3. Widgets the modules use are in `toolkit-widgets` `commonMain` already (Theme, Label, Icons, menus, popups, the undo
   stack): nothing to move.
4. `editor-module-api` multiplatform: `FilePath` in its types, seams from decision 4, AWT moved to `jvmMain`.
   The consumers take the new API.
5. `editor-module-host` multiplatform (documents, history, keymap, docking, commands in `commonMain`).
6. `editor-module-frame` multiplatform: the desktop frame in `jvmMain`, the browser frame in `wasmJsMain`.
7. A minimal browser host app (in this repo, not published) showing a module; CI runs the wasmJs tests and takes a
   screenshot in headless Chromium.

Accept (backlog IDE-62): both targets compile, their unit tests pass in CI on Linux, Windows and macOS, and the browser
host shows a module.

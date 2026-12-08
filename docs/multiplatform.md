# The host on every platform (IDE-62, IDE-63)

Isabella, 12-08: the host and the frame are multiplatform, and dittoCAD runs in the browser (wasm). Editor modules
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
6. **Native (IDE-63/64).** Compose UI has no Windows or Linux native target, so the desktop frame stays JVM. A module
   compiled for native runs in a JVM host through its C interface; that is IDE-64's design, after this.

## Landings

Each landing keeps every JVM consumer working (moonshine, dittoCODE) and is published as a host version. The
API change (landing 4) is one minor version, with moonshine and dittoCODE moved in the same step.

1. `toolkit-app-shell` keys to `commonMain` (`KeyCodes`, `KeyChord`, `Keymap`, `KeyDeclaration`, commands); AWT
   mapping in `jvmMain`. Module becomes multiplatform (jvm + wasmJs).
2. `toolkit-files`: `FilePath`, `FileStore`, `Preferences` in `commonMain`; nio store in `jvmMain`; browser store in
   `wasmJsMain`.
3. Widgets the modules use move from `toolkit-ui` to `toolkit-widgets` `commonMain` (Theme, EditorTheme, Label,
   Icon(s), IconButton, MenuItem, PopupMenu, Separator, Splitter, Tip, ListScrollbar, ScrollColumn, SearchField,
   PanelHeader, EmptyMessage, Metrics...). `toolkit-ui` re-exports nothing: callers import the new place.
4. `editor-module-api` multiplatform: `FilePath` in its types, seams from decision 4, AWT moved to `jvmMain`.
   moonshine and dittoCODE take the new API.
5. `editor-module-host` multiplatform (documents, history, keymap, docking, commands in `commonMain`).
6. `editor-module-frame` multiplatform: the desktop frame in `jvmMain`, the browser frame in `wasmJsMain`.
7. A minimal browser host app (in this repo, not published) showing a module; CI runs the wasmJs tests and takes a
   screenshot in headless Chromium.

Accept (backlog IDE-62): both targets compile, their unit tests pass in CI on Linux, Windows and macOS, and the browser
host shows a module.

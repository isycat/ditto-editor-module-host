# The module API split: declarations and content

The editor module API is split in two, so that what a module declares can run in another
runtime than the host and compile for every target, Linux and Windows native included, with no Compose interface.

## Modules

```
toolkit-model         KeyChord, KeyCodes, KeyDeclaration, KeyContext, KeyScope, KeyCommand, ProgramCommand,
                      Editing/WindowCommands, Keymap, PersonKeymap; UndoStack          common, Compose runtime only
editor-module-api     declarations: ids, file types, commands, keys, documents as data,
                      services, the log, the API version                               common, Compose runtime only
editor-module-api-ui  content: what a module draws (documents' Content, panels, layers,
                      bar items, Preferences pages), icons, menus, KeyAction           common, Compose UI
```

Compose's runtime (snapshot state) is published for every Kotlin target, Linux and Windows native included, so the
declarations keep observable state (a document's title and dirty flag) and still build everywhere. Nothing in them
names a Compose UI type: no `@Composable`, `Modifier` or `ImageVector`.

Packages stay as they are (`com.isycat.editormodule.extension`, `toolkit.appshell.keys`, `toolkit.ui.model`): a
module moves by changing its dependency from `editor-module-api` to `editor-module-api-ui`, which carries the
declarations with it. A module's part that runs in another runtime depends on `editor-module-api` alone.

## Types

| Declarations (`editor-module-api`) | Content (`editor-module-api-ui`) |
|---|---|
| `EditorModule`: `id`, `name`, `apiVersion` | `EditorExtension : EditorModule`: `install(EditorExtensionHost)` |
| `ModuleDeclarations`: `command`, `keys`, `shortcuts`, `service` | `EditorExtensionHost : ModuleDeclarations`: `files`, `panel`, `layer`, `barItem`, `preferences` |
| `ModuleContext`: workspace, files, log, scope, preferences, keys, `runs(…, KeyChord)`, `shared`, `service` | `DocumentContext : ModuleContext`: the host's documents (`open`, `show`, `close`, `preview`, `keep`, `replace`, `documentInFront`), `runs(…, KeyEvent)` |
| `FileType`: `id`, `name`, `extensions`, `imports` | `FileDocumentType : FileType`: `icon`, `open`, `new`, `recover` |
| `DocumentModel`: file, untitled, title, tip, dirty, undo, `snapshot`, `saveAndWait`, `discard`, `perform`, `keyActions`, views, `close` | `EditorDocument : DocumentModel`: `icon`, `taskbarGroup`, `Content`, `commands()`, `takeKeyboard` |
| `TextModel : DocumentModel` | `TextDocument : EditorDocument, TextModel` |

A file type opens documents with content, so `open`, `new` and `recover` stay with the content; a part in another
runtime serves the document through a service the declarations name (`ModuleDeclarations.service`).

## The version check

`EditorModuleApi.VERSION` is a `const`: a module's `override val apiVersion = EditorModuleApi.VERSION` takes the
value it was compiled against. The host installs a module only where the major versions match and the module's
minor is at most the host's; otherwise it logs, naming the module, its version and the host's, and leaves it out.

## One way to save

`snapshot()` for content the host writes (Save, Save as); `crashCopy()` for the copy the host keeps against a crash, by
default the same; `saveAndWait()` for a document that writes itself, which gives a `crashCopy()` of its own if its unsaved
work is to survive a crash. `save()` and `autoSave()` go: a document that saved itself in `save()` does it in `saveAndWait()`.
Saving by itself (`savesByItself`) runs `saveByItself()`, by default `saveAndWait()`: code that formats as Save
writes leaves typed text as it is there. A program that saves a document to its own file outside the host's
documents (a tab's save prompt, `TabClosing`) calls `saveToItsFile(files)`, which writes the snapshot or asks the
document.

## What else moves

- `taskbarGroup` leaves the document: the JVM frame's `WindowSpec` takes it as a hint where a window shows one
  document alone (code's own group on Windows).
- Key declarations and actions carry no icon (none used one); `MenuItem` is content.

## Landing

One host minor version (0.7.0), every program on the host moved onto it in the same day:

1. `toolkit-model` out of `toolkit-app-shell` and `toolkit-widgets` (packages unchanged).
2. `editor-module-api` / `editor-module-api-ui` as above; the version check; one way to save.
3. The declarations built for every target (linuxX64, mingwX64 too), checked in CI.
4. The programs on the host on 0.7.0.

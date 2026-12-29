# Host 0.55.0

It takes compose-lib 1.0.41.

## Feedback of the program's own, now the shared card (F12)

A program with a feedback dialog and a picture markup of its own can delete both. The shared card is on as soon as the program sets
`BugFiling.source`, and does what such a dialog did:

- **Opened from a menu, a button or another key:** `LocalBugReporter.current?.start()`, in any window of the host's. A program that lets the
  person choose another key than F12 answers true for F12 in `ownsKey`.
- **Kept where and how the program keeps reports:** set `BugFiling.filer`. It is given the words, both pictures, the marks, the document where
  the person ticked it, and `BugSource.attachments` as they were when the card was asked for (state, an error log). It returns the place, which
  the notice shows. Null, as before, keeps them with every program's.
- **Its own keys for the marks:** `MarkupKeys.installed`, or `MarkupKeyBindings.of(keymap)` from the host's keymap.
- **Its own languages:** the card's words are the toolkit's, translated by what `Languages.add` was given.

For every program:

- Where the window's picture cannot be taken, the card opens without one and says why, where it only failed before. The report then has an empty
  picture of one pixel and `no-picture.txt`.
- The mark colours have names (Red, Orange, ...) in place of "Colour #E53935".

## The title bar of a window with nothing open yet (`StartTitleBar`)

A project browser, or any window of a program's own that opens before it has `HostDocuments`, takes the same title bar as the editor's window:
mark, name, menu, +, quick search, undo and redo, and the window's buttons.

```kotlin
val bar = rememberStartBar()
// The JVM: the system's caption comes off where it can, and `rememberWindowControls` is null where it stays.
AppWindow(ownTitleBar = true, state = state, onPreviewKeyEvent = bar::key, …) {
    val controls = rememberWindowControls(state)
    Column { StartTitleBar("Example", bar, keymap, menu = { … }, onClose = ::quit, controls = controls, onNew = ::newProject, startTab = false); Browser() }
}
// A native window: runWindow(ownCaption = true) { window -> … controls = window.controls … }, in a Box with Modifier.routesKeys(bar) (from 0.57.0).
```

- The keys the menu's rows name act by themselves, as do quick search's and New's, by the person's own keymap. Quick search finds the menu's rows, and
  what `found` adds, such as projects opened lately.
- `startTab = false` for a program without a start tab, as in `EditorProgram`.
- `waiting = true` while the program opens what was chosen: only the window's own buttons act then.

## Number fields

- `NumberField(logarithmic = true)` for a wide range above 0, as 0.01 to 100, as compose-lib's `Limits` has it.

## Native programs

- On Windows the notice of a crash, and its "Copy the path", say the reports' directory with `\`, where they said it with `/`.

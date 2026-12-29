# Host 0.51.0

It brings compose-lib 1.0.22 and compose-kmp 1.13.0-25, and all of [0.50.0](moving-to-0.50.0.md), which was not released itself.

## Several save types, a project's directory among them (EDITOR-208)

- `FileDocumentType.saveTypes: List<SaveType>` is what its documents can be saved as: `SaveType(name, extensions, about)`, `about` its
  tooltip in the dialog's list. One without extensions is a project's directory. The first is what a new document starts on, one saved
  before starts on what it is; it is read each time the dialog opens. Empty, as before: one file with the type's first extension.
- `DocumentSnapshot.write` gets a directory's path with nothing added; it makes the directory itself. A file without an ending of its
  type gets the first.
- `saveTitle` is the dialog's title, "Save design". Without it that stays "Save" and the document's name.
- A directory opens, and stands under Recent, as the first type that has one among its save types and whose `open` takes it. A type
  with one is therefore asked about directories.
- A copy to download is always one file.
- Programs with dialogs of their own: `HostDialogs.saveAs` gives the file and its type. Without it `saveFile` is asked, and the file's
  ending tells the type. The system's dialogs list no directory; the host's own does, and the browser's.
- A directory that is there already is opened by the dialog, not saved into. A type with `intoEmpty = true` can go into one that holds
  nothing, or only git's own files, a readme and a licence, as one just cloned; its `write` leaves those as they are.

## Colours, reasons and "Mixed" (EDITOR-203, EDITOR-204, EDITOR-210, EDITOR-211)

- `PanelAction(color = …, why = …)`: an icon in a colour of its own, and what is missing while the button is off.
- `IconButton`, `Button` and `Switch` of toolkit-widgets take `why` too, as do compose-lib's own parts that can be off.
- The host's own menu entries say why they are grey.
- `NumberField(value = null)` and `AxisNumber(mixed = true)` read "Mixed" until a number is typed, which goes to `onChange`.

## More in compose-lib 1.0.22

- `SecondView(SecondViewPlace("key"), …)` keeps its own place, size and whether it is open, over a restart too; it never leaves the
  window and is sized at every edge (EDITOR-209). A program takes out what it wired for that.
- `Section(count = …)`; a white swatch in a tree has an edge (EDITOR-206, EDITOR-211).
- `SelectMenu` is a searched list with no field: it opens on the entry chosen, and can have a foot that stays put (EDITOR-213).
- Menus write a shortcut one way, "Ctrl+V", also where a program gives "Ctrl V".
- `ColourField(warning = …)` shows a warning sign that says what is wrong with the colour, as one that can't be printed.

## The keyboard in panels and dialogs (compose-lib 1.0.22)

- A panel's heading is one button over its whole width and the first stop in it for the keyboard: F6 goes to it, Tab to its first field. A
  program's own tests that press F6 into a field press Tab after it.
- A dialog opens with the keyboard in its first field, or on its main button. One that opens in an empty search gives that `onEscape`, so
  that a single Escape closes it.
- After Tab to a notice's button and Enter, typing goes on in the document (EDITOR-125).
- F6 comes back to a view from the panels that float over it.

## The originals' look and behaviour (compose-lib 1.0.22)

- Floating panels stand 10 from the edges and from each other. A folded one hides its buttons.
- In trees a step is 22, an icon 18, every row has its eye, and a second slow press renames.
- Submenus open at once. A `Dialog` without content closes by a press beside it.
- `BarPlace.At` has four new values, and `Limits(marked = true)` marks a slider's steps.
- `PanelsBeside` is a page, such as the start page, that gives way to a `PanelArea` beside it.
- The grid's look, `GridLook`, and resize pointers, `Modifier.resizes`, are shared. An edge that resizes never shows the hand.

## Two documents side by side (EDITOR-8, with compose-lib's `TitleBar(sides = …)`)

`EditorProgram(splits = true)` turns it on. A program that doesn't set it changes in nothing.

- A tab pulled off the bar and let go on the right 35 % of the document's area shows its document beside the rest. The place it would have
  is lit before it is let go. Elsewhere it goes to a window of its own, as before, or, with `tearsOff = false`, back to its place.
- Each side's tabs stand over its document in the title bar, with no line between them there.
- A tab goes to the other side let go on its tabs or on its document. As a side's last tab closes or leaves, the other side fills the window
  and goes on as it was, its document not composed anew.
- The edge between the two drags, under the resize arrows. Neither side gets narrower than 220; under half of that it folds away, and the
  edge stays to pull it back. A double press puts the edge in the middle. The main window's share is kept for the next run.
- One document shows on both sides at once where it can (`EditorDocument.anotherView`): the only one open, let go on the right part, and any
  other with Ctrl held (Option on a Mac) as it is let go on that part or on the other side. A side has one view of a document: moved
  to where another is, that one closes.
- One side is in use: the last one pressed on or that the keyboard came to. `front`, `worksOn`, `frontOf(window)`, the panels, undo and
  every command go by it. What opens, opens there. Ctrl+Tab goes through the first side's tabs, then the second's.
- The start and the panels docked in the middle are on the first side alone.
- Preferences, and what else covers the window (`EditorDocument.coversWindow`), cover both sides.
- F6 goes to the side in use and the panels over its view. Files carried over a side bring it into use, and go to its document.
- Windows that tabs were dragged out to split too. A window opened under 600 wide shows one document.

A document shows in two places once it makes another view of itself:

- `EditorDocument.anotherView` gives a document of the same file, work and undo, with its own scrolling, selection and caret. Keep what they
  share in an object both hold. It is null by default, and the document then shows on one side alone, as before.
- Each view is closed by itself; let go of what they share with the last. Saving either saves both, the save prompt asks once, as the last
  closes, and one copy is kept against a crash.

For a program's own use:

- `HostDocuments.split(document)` splits by itself, as to put back a split a session was closed with; `splitOf(window)` tells whether a
  window is split, what is in front of each side and which is in use; `documentsIn(window, second)`, `moveInto(document, window, index, second)`
  and `turnTo(window, second)` work on one side.
- `HostDocuments.showTwice(document)` shows it on the other side too; `sameWork(one, other)` tells whether two are views of one document.
- Two documents show at once, so a document that draws into its window's one surface leaves `splits` off.
- Whether a document shows is `LocalDocumentShown`, as before; it is no longer the same as being `front`.

## A drag taken back leaves no step (MS-ALIGN-29)

- `Edit.changesNothing` says that doing the edit leaves everything as it was. A gesture whose last steps say so ends without them in the
  history, with nothing to redo, and the document is as saved as before. A program gives it one line for each of its own kinds of edit.

## Crashes, old Linux and Java windows on Windows (EDITOR-108, EDITOR-35, EDITOR-66)

- Windows: a crash leaves `minidump.dmp` beside `report.txt`, written by a process of its own (`CrashReport.MINIDUMP`). The
  `Crashes.report` of a run that goes on has none.
- `CargoLibrary` on a Linux host links against glibc 2.28 with the pinned Zig, C code included; a program can drop its own linking for that.
- An OpenGL context Windows refuses for a moment is asked for again for up to 100 ms, and opengl32.dll is loaded before the first pixel
  format.

## Recent files' menu on the start page (TRACE-ALIGN-22)

- A right press on one of the host's own recent files or directories has Show in the file manager and Remove from the list. A program
  that gives its own `RecentDocument`s sets `menu = { recentMenu(state, file, missing) }` and `onRemove = { state.forgetRecent(file) }`.

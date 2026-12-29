# Host 0.51.0

It brings compose-lib 1.0.19 and compose-kmp 1.13.0-25.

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

## More in compose-lib 1.0.19

- `SecondView(SecondViewPlace("key"), …)` keeps its own place, size and whether it is open, over a restart too; it never leaves the
  window and is sized at every edge (EDITOR-209). A program takes out what it wired for that.
- `Section(count = …)`; a white swatch in a tree has an edge (EDITOR-206, EDITOR-211).
- `SelectMenu` is a searched list with no field: it opens on the entry chosen, and can have a foot that stays put (EDITOR-213).
- Menus write a shortcut one way, "Ctrl+V", also where a program gives "Ctrl V".
- `ColourField(warning = …)` shows a warning sign that says what is wrong with the colour, as one that can't be printed.

## The keyboard in panels and dialogs (compose-lib 1.0.19)

- A panel's heading is one button over its whole width and the first stop in it for the keyboard: F6 goes to it, Tab to its first field. A
  program's own tests that press F6 into a field press Tab after it.
- A dialog opens with the keyboard in its first field, or on its main button. One that opens in an empty search gives that `onEscape`, so
  that a single Escape closes it.
- After Tab to a notice's button and Enter, typing goes on in the document (EDITOR-125).
- F6 comes back to a view from the panels that float over it.

## The originals' look and behaviour (compose-lib 1.0.19)

- Floating panels stand 10 from the edges and from each other. A folded one hides its buttons.
- In trees a step is 22, an icon 18, every row has its eye, and a second slow press renames.
- Submenus open at once. A `Dialog` without content closes by a press beside it.
- `BarPlace.At` has four new values, and `Limits(marked = true)` marks a slider's steps.
- `PanelsBeside` is a page, such as the start page, that gives way to a `PanelArea` beside it.
- The grid's look, `GridLook`, and resize pointers, `Modifier.resizes`, are shared. An edge that resizes never shows the hand.

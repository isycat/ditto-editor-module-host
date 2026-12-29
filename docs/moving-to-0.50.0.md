# Host 0.50.0

## Files carried over a window, before they are let go (EDITOR-196)

- `EditorDocument.carryTarget: CarryTarget?` takes all that other programs carry over the window while the document is in front:
  files, directories and selected text. `EditorProgram(startCarryTarget = { documents -> … })` does the same over the start. With one,
  the host opens nothing and shows no hint: the target does both. Without one nothing changes (`dropPatterns`, `dropped`).
- `over(what, at)` comes at each move, `at` in the window's pixels as `boundsInRoot` has them, and answers `DropEffect.NONE`, `COPY` or
  `LINK`, which the system shows at the pointer. A link shows as a copy where the program it comes from allows none. After `NONE` nothing
  is dropped. `left()` ends a carry that is not let go; `dropped(what, at)` ends one that is, with no `left()` before it.
- `Carried` says what is known by then. On desktops `files` and `directories` are named, and `kinds` is empty. In a browser both are null,
  `kinds` has the MIME types and `count` how many there are, directories among them; Safari tells neither. The files are also null
  where Java's window can't read them before the drop.
- `LetGo` has it all. In a browser its files are copies kept among the program's files, side by side under their own names, and each
  directory a copy called "<name> (copy)"; what `dropped` answers false to is deleted again.
- Windows' own picture of the files isn't drawn over a window whose document or start has a target. The other systems and browsers draw
  theirs in any case.
- A tab, or the start's, that something from outside is held over for 600 ms comes to the front.
- Modules that draw their own window: `WindowCarry` (editor-module-host) is all of this without the frame. Its window tells it of each move.
- Native windows need compose-kmp 1.13.0-24, which the host brings. There a `dragAndDropTarget` that starts for anything now hears of
  text too: `files` is empty then and `text` has it.
- Java windows: a drop target may answer a drag itself with `acceptDrag` or `rejectDrag` on its `DropTargetDragEvent`.

## The file picker's keys work after a click (EDITOR-ALIGN-40, compose-lib 1.0.17)

- Backspace, Enter, Escape and Alt with the arrows did nothing after a button, a place, a step of the path or a column's name was clicked.
  The files now have the keyboard of their own, and get it back from whatever else is clicked. Tab and F6 still reach everything.
- Escape goes one step back at each press: an open menu closes, a search that has the keyboard is emptied, a field gives the keyboard to
  the files, and from there the picker is cancelled. A search without the keyboard is left as it is.
- Open and Choose directory start on the files, not in the search; letters typed there still narrow them. A test that sends keys to the
  field that has the focus sends them to the window instead.
- Back and forward choose the directory just left, as Up does. Enter on a file while saving saves, and asks before it replaces.
- Every dialog keeps its keys once the button that had them is turned off or gone.

A program changes nothing.

## The middle button and panels' titles (EDITOR-ALIGN-42, compose-lib 1.0.17)

- Every scrolling area has middle mouse scrolling by itself, popups included: a program takes out its own `middleScroll` and
  `middleButtonAutoScroll` there, and needs `middleScroll` only for bare `Modifier.scrollable`, scrolling of its own and canvases.
- The docked panels scroll as one under the middle button where they don't fit.
- A floating panel's title has a faint light from its top edge under the pointer.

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
- A directory that is there already is opened by the dialog, not saved into.

## Colours, reasons and "Mixed" (EDITOR-203, EDITOR-204, EDITOR-210, EDITOR-211)

- `PanelAction(color = …, why = …)`: an icon in a colour of its own, and what is missing while the button is off.
- `IconButton`, `Button` and `Switch` of toolkit-widgets take `why` too, as do compose-lib's own parts that can be off.
- The host's own menu entries say why they are grey.
- `NumberField(value = null)` and `AxisNumber(mixed = true)` read "Mixed" until a number is typed, which goes to `onChange`.

## More in compose-lib 1.0.17

- `CarriedStack`, `CarriedWords`, `CarriedAtPointer` and `Modifier.takesDrop` draw what is carried in and the places that take it
  (EDITOR-198), for a `CarryTarget` above.
- A number being dragged goes back as Escape is pressed, not at the next movement; a drag begun with Shift is slow from the start
  (EDITOR-202).
- A tree keeps the keyboard after its menu closes (EDITOR-200), asks for its rows as they are drawn, and can have its rows dropped on a
  view; panels can be folded and found from outside, with margins for each side (EDITOR-201).
- `SecondView(SecondViewPlace("key"), …)` keeps its own place, size and whether it is open, over a restart too; it never leaves the
  window and is sized at every edge (EDITOR-209). A program takes out what it wired for that.
- `Section(count = …)`; a white swatch in a tree has an edge (EDITOR-206, EDITOR-211).
- `SelectMenu` is a searched list with no field: it opens on the entry chosen, and can have a foot that stays put (EDITOR-213).
- Menus write a shortcut one way, "Ctrl+V", also where a program gives "Ctrl V".
- `ColourField(warning = …)` shows a warning sign that says what is wrong with the colour, as one that can't be printed.

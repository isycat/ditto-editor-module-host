# Host 0.50.0

It brings compose-lib 1.0.18. Never take compose-lib 1.0.17 by itself: docked panels don't appear there while another panel floats.

## Pictures in a `SharedView` (EDITOR-192)

- Windows: the host asks a picture for its handles once (`takeHandles()`), keeps them open for as long as the picture may be shown again,
  and closes them once, when it is `retired` and no view has it, or it is garbage. Since 0.46.0 it took and closed them at every import:
  a view could stay black, and one shown again could close a handle of something else in the program. A producer still closes none it
  gave, and marks its pictures `retired` as it closes, so that their memory goes at once.
- `SharedPictures.refuse(picture)` is new, called for a picture OpenGL could not import: neither its ready semaphore was waited on nor
  its done semaphore is ever signalled. By default the producer does nothing and never draws into that picture again. To use it again,
  override it: free it, and wait on ready yourself, not on done.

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

## The file picker's keys work after a click (EDITOR-ALIGN-40, compose-lib 1.0.18)

- Backspace, Enter, Escape and Alt with the arrows did nothing after a button, a place, a step of the path or a column's name was clicked.
  The files now have the keyboard of their own, and get it back from whatever else is clicked. Tab and F6 still reach everything.
- Escape goes one step back at each press: an open menu closes, a search that has the keyboard is emptied, a field gives the keyboard to
  the files, and from there the picker is cancelled. A search without the keyboard is left as it is.
- Open and Choose directory start on the files, not in the search; letters typed there still narrow them. A test that sends keys to the
  field that has the focus sends them to the window instead.
- Back and forward choose the directory just left, as Up does. Enter on a file while saving saves, and asks before it replaces.
- Every dialog keeps its keys once the button that had them is turned off or gone.

A program changes nothing.

## The middle button and panels' titles (EDITOR-ALIGN-42, compose-lib 1.0.18)

- Every scrolling area has middle mouse scrolling by itself, popups included: a program takes out its own `middleScroll` and
  `middleButtonAutoScroll` there, and needs `middleScroll` only for bare `Modifier.scrollable`, scrolling of its own and canvases.
- The docked panels scroll as one under the middle button where they don't fit.
- A floating panel's title has a faint light from its top edge under the pointer.

## More in compose-lib 1.0.17

- `CarriedStack`, `CarriedWords`, `CarriedAtPointer` and `Modifier.takesDrop` draw what is carried in and the places that take it
  (EDITOR-198), for a `CarryTarget` above.
- A number being dragged goes back as Escape is pressed, not at the next movement; a drag begun with Shift is slow from the start
  (EDITOR-202).
- A tree keeps the keyboard after its menu closes (EDITOR-200), asks for its rows as they are drawn, and can have its rows dropped on a
  view; panels can be folded and found from outside, with margins for each side (EDITOR-201).

## The keys of every window (EDITOR-ALIGN-36, EDITOR-ALIGN-38, compose-lib 1.0.18)

- Ctrl+Tab brings back the tab used last (`Command.LAST_USED_TAB`): while Ctrl is held, each Tab goes one further back in the order of last
  use. Ctrl+Shift+Tab goes the other way (`Command.LONGEST_UNUSED_TAB`). `Command.NEXT_TAB` and `PREVIOUS_TAB` still go by place, on
  Ctrl+Alt+Right and Left.
- Ctrl+Shift+T brings back the tab closed last, where it stood, then the one before it (`Command.REOPEN_TAB`, `HostDocuments.reopen`). A
  document that was never saved is not among them.
- F6 moves the keyboard round the window: title bar, left panels, view, right panels, bottom panels, status bar; Shift+F6 goes back
  (`Command.NEXT_AREA`, `PREVIOUS_AREA`). Panels floating at a side of the view count as that side's. A text or a document with its own use
  for either key, as Rename on Shift+F6, keeps it.
- Tab hides the panels of a `PanelArea` while its view has the keyboard, or nothing has, and shows them again. In a field, a panel or on a
  button it goes on as before. A document whose `keyActions` use Tab keeps it. A program that hid its panels by a Tab of its own takes that
  out, and puts no `AroundView` round its view: the frame has one.
- All are on in every program, in `Command.STANDARD` and on the keys page.
- A key pressed just as the view it was in goes reaches the program, in native windows and pages too. It was lost before.

## What is typed is kept (compose-lib 1.0.18)

- Closing a tab, quitting, saving and turning to another tab first keep the value still being typed, for the document it was typed for. The
  keyboard stays in the field, so typing goes on where the question is answered with Cancel.
- A program that saves, closes or changes what a field belongs to by a way of its own calls `com.isycat.compose.ditto.keepTyped()` before.
  It takes the place of `TextFocus.keepTyped()`.

## The menu in text fields (EDITOR-ALIGN-37, compose-lib 1.0.18)

- A right press in any field, area or search opens Cut, Copy, Paste and Select all, on every target. An entry that can't run says why.
- What a field's program adds comes after a line: `LocalFieldMenu` for all fields under it, and a `PropertyRow` adds "Back to the default"
  by itself. A text field of a program's own has the same menu by `rememberTextMenu`, `Modifier.textMenu` and `TextMenuPopup`.
- dittoCODE's editor draws its text itself and keeps the menu it has.
- A right press on a setting's name has Copy, Paste and the way back. `RowValue` tells it the value of a program's own control.

## Faults mended (compose-lib 1.0.18)

- A `NumberField` with no value ("Mixed") is entered by a click also where it has a word, steppers, an error, or a sum with no number to drag.
- `NestedList`, `TabularList` and `Table` have the keys again once a row's menu is shut, as `Tree` has since 1.0.16.

## Panels over a view are sized by their edges, and stay so (EDITOR-ALIGN-39, compose-lib 1.0.18)

- The free side edge and the bottom edge of every panel in a `PanelArea` are taken on their line, 6 outside it or 4 within, with the
  system's resize arrows on Windows and Linux. A panel dragged taller than what it holds is drawn that tall. A double press on an edge
  undoes it. Those 6 beside and under a panel are the edge's: a press or the wheel there doesn't reach the view.
- The host keeps where the panels stand, their sizes and folds in the program's preferences, one entry for each `EditorDocument.editor`
  (`panel-places.<editor>`). A program changes nothing.
- `PanelPlaces(saved = …)` with the same text at every start is a program's own first layout, and what the host kept goes over it. A
  program that hands back what it kept itself still has its own, and can take that out. New `PanelPlaces` given to a `PanelArea` that
  is shown already, as "Reset layout" does, set the panels back for good.
- A window without the host's frame gives `LocalPanelsKept` a `PanelsKept` of its own to have them kept.
- `OverPanelColumn` and `OverPanelsFloating` only lay panels out, as before: a program on them wires its own edges.

## New documents, Save as and unsaved work of an editor in another runtime (EDITOR-163)

A program whose documents are another runtime's (`DocumentService`, `JvmDocumentService`, `EmbeddedDocument`) only opened files that were
there. Its file type can now give all that `FileDocumentType` asks for:

- `EmbeddedDocument.new({ service }, type, FilePath.of("Untitled.txt"), directory, scope, failed)` for `new`: the tab shows at once, and
  Save asks where. The other runtime makes the document in `JvmDocumentService.make(type, directory)`.
- `EmbeddedDocument.recover(service, type, copy, file, directory, scope, failed)` for `recover`: `JvmDocumentService.readKept` reads the copy.
- Save as, and the copies kept against a crash, need nothing from the program: the document's own `snapshot`, `saveAndWait(file)` and
  `crashCopy` are used where it is. Its work is kept as the system ends the program and after a failure too.
- `EmbeddedDocument.file` and `untitled` follow the document.
- The service's version is 2: both runtimes take the same host. One of its own implements `new`, `recover`, `saveTo` and `copy` where it
  has them; `DocumentState` has `file`, `untitled`, `copied` and `number` at its end, all with defaults.
- `DocumentSnapshot.filesOf(files, file)` gives what a snapshot would write as `file`, with nothing written.

## Keys of a view that hears its own (EDITOR-162)

- `LocalEmbeddedKeyHandler` is public, on every platform. A document whose view is drawn elsewhere (a module of its own, another runtime)
  reads it in its content and gives it the keys the view leaves: `keys.pressed(chord, preview = false)`. The program takes the key as if
  it were pressed in the window, and the answer is whether it did anything with it. An `EmbeddedDocument` made only to pass keys on can go.

## Embedded editors in a browser (EDITOR-161)

- `EmbeddedEditor`, `EditorSurface` and `EditorBounds` are common code, so a page has them too: an embedded editor stands in its tab, and
  is hidden while a menu, a dialog or a popup is over it. `EditorBounds.parent` is 1 there, the page.
- For a view that is an element of the page: `ElementSurface(element)`, kept by the document, shown by `EmbeddedElement(surface, modifier)`
  in its content, `surface.focus()` in `takeKeyboard` and `surface.close()` in `close`. The element goes in the page as it first shows. A key it
  doesn't take, its event's default not prevented, is the program's.

## Smaller

- Java windows: Escape closes a dialog of the program's that has a window of its own (project settings, export, the keyboard shortcuts), where
  nothing in it took the key, as in native programs (EDITOR-92).
- Native: a window that a tab was dragged out to has its title in the main window's form (EDITOR-72).

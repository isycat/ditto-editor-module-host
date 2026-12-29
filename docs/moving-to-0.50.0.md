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

## More in compose-lib 1.0.17

- `CarriedStack`, `CarriedWords`, `CarriedAtPointer` and `Modifier.takesDrop` draw what is carried in and the places that take it
  (EDITOR-198), for a `CarryTarget` above.
- A number being dragged goes back as Escape is pressed, not at the next movement; a drag begun with Shift is slow from the start
  (EDITOR-202).
- A tree keeps the keyboard after its menu closes (EDITOR-200), asks for its rows as they are drawn, and can have its rows dropped on a
  view; panels can be folded and found from outside, with margins for each side (EDITOR-201).

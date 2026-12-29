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

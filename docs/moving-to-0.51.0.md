# Host 0.51.0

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

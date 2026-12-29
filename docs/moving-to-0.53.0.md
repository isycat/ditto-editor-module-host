# Host 0.53.0

It takes compose-lib 1.0.31. `SegmentedChoice` lit the first place, whichever was chosen, from 1.0.19 to 1.0.26: that is mended in it.

## Carrying something from one document to another (EDITOR-231)

- `LocalDocumentTabs.current` in a document's content gives the tabs of its window. While the document carries something of its own, as a
  card, it calls `tabs.over(at) { it takes the card }` at each move, `at` in the window's pixels (`localToWindow`). The answer is the other
  document whose tab lies there and takes it, or null. That tab has a ring, and its document comes to the front after 600 ms. Held over its
  own tab, the document comes back.
- `tabs.left()` once it is let go or taken back.
- Until then the document it began in stays composed behind the one shown, with no `keptComposed` needed: its gesture goes on, and what it
  draws in a popup, as `CarriedAtPointer`, still shows. `LocalDocumentShown` is false in it meanwhile.
- Letting go over the other document's own page is the program's: `at` is still the window's, and `DocumentContext.documentInFront` says
  what shows.

## Dragging in lists, and files over the start page (EDITOR-232, compose-lib 1.0.25)

- `ItemList`, `Tree` and `ReorderList`: `onOver(keys, drop)` says where what is dragged in them would go, null where it would stay as it
  is, or its place is refused. Each place is told once, and null as the drag ends, after `onMove`.
- `CarriedStack(pictureSize = DpSize(66.dp, 93.dp))` for upright pictures; 96 by 64 without it.
- The host's start page scrolls while files are held near its upper or lower edge. A program with a `StartPage` of its own gives
  `carried = { place }`, as its `startCarryTarget` hears it. Lists on the page that are dragged in scroll it too.
- A row that takes something in has a ring of 2 and a 12% tint, in every list.

## A project opened by a file in it (EDITOR-233)

- Where the document a type opens says another `file` than the one asked for, one that is there and that the program opens, as a project's
  directory opened by the file at its head, that `file` is noted among the recent ones. A document already open of it comes forward, and the
  one just read is closed. Asked for by the same file again, an open project comes forward with nothing read. A program that gave back its
  open document from `FileDocumentType.open` for this takes that out.

## The browser's save dialog (EDITOR-208)

- Choosing another type takes off the ending of any of the document's `saveTypes`, not only of the type chosen before, so a project's
  directory never keeps a file's ending. An ending of none of them is the name's own and stays.
- The type's field is as wide as the desktop picker's, so "Project directory (for git)" stands in it whole.

## Enter after a menu was closed (EDITOR-193)

- A button that opens a menu leaves the keyboard to the view as it is clicked, so Enter after a tool never opens that menu again. A
  program's own button with a `Menu` takes `Modifier.opensMenu()`.

## The keys after a press on a tab (EDITOR-193)

- A press on a document's tab leaves the keyboard to its view, whatever had it before: a panel's field, another document or Preferences. The
  view keeps it where it was in it; one that had none gets it at the first thing in it that takes it, and `takeKeyboard` is called.
- `keysToFront` is true after it, where a press on the document's own tab took the editing keys from it before.

## Crash reports

- A native program's `Crashes.report` right after another one waits for that, up to 5 s, and has all its files. It had its `report.txt` alone.

## Native Windows programs start again (0.51.0 and 0.52.0)

- A program's library that marks no export of its own lost `toolkit_program_main`, and the single-file launcher ended with exit code 70. A
  mark added for it in the program does no harm and may go.

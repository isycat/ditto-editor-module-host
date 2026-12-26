# Host 0.45.0

## Do this when you raise the version, if your native program hands keys to `BugReporter` itself

- Ask `reports.holds(it)` before your own keys, first in the window's `onPreviewKey`: `reports.holds(it) || ...`. Without it, a key your program binds still acts while F12's card is on its way. `runEditor`, `AppWindow` and `AppDialog` do so by themselves.

## If your program has a `BugSubmitter` of its own

It works as before and sends no attached files. To send them, override the `submit` that is given `files` and say in its
answer which were not sent.

## New

- **A modifier key alone is a key like another.** `KeyChord.alone(KeyCodes.ALT)` (Shift, Ctrl and Meta too) can be a command's default, stands in a keymap file as `Alt`, and is recorded on the keys page by pressing and letting go of the key by itself. It clashes with `Double Alt` only, never with `Alt+Enter` and the like.
- **What a command hears of it.** Give the action a hold: `KeyAction(declaration, hold = KeyHold(pressed = { … }, cancelled = { … }) { /* released */ }) { … }`. For a command of the program's, override `HostDocuments.holdOf(command)`, or `EditorDocument.holdOf(command)` for the document in front. After `pressed` comes exactly one of `released` and `cancelled`. It is cancelled by any other key or modifier, a press of the mouse, a turn of the wheel, and the window's losing the keyboard, as Alt+Tab does. What cancelled it still does its own work. Telling a tap from a hold is the program's own, by the time between the two.
  - A command with no hold runs as the key is let go, if nothing cancelled it. Bound to an ordinary key too, that key only runs it.
  - AltGr is never Alt.
  - While the key is bound the system never gets it, so Windows opens no window menu and a browser no menu bar. In one of the host's fields, or under a menu, it does nothing and still opens nothing. Unbound, it is the system's as before. The Windows key bound as Meta still opens Start.
  - A view that edits text hears it as any other place does, unless it says it is a field (`TextFocus.entered`). In a web page the key's letting go is heard there too, though Compose tells of no key let go while text is typed.
  - An editor embedded in a program of another runtime (`DocumentService.nextKey`) passes on chords, not modifier keys alone.
- A native macOS program's window now hears Shift, Ctrl, Option and Cmd pressed by themselves, so double taps work there too.
- Files a person attaches to F12 feedback go to dittoSPACE with it (EDITOR-ALIGN-17). They are there as its page opens in
  the browser. A file over one of dittoSPACE's limits is not sent, and a notice names it and the limit; the rest still
  goes. Files are sent as they are: names of home directories are taken out of the report and of the program's own text
  files, not out of a person's.
- F12's card in the main window of a native program run by `runEditor` has its Attach files button too.
- What a program attaches (`BugSource.attachments`) is sent whole. Until now a file over 128 KB was left out without a word.
- Web pages: a `DittoSpaceBugSubmitter` given a `post` of the page's own opens the review page in a new tab, which can't reach
  the program's page (EDITOR-112). Where the browser blocks the tab, submitting fails and says the address. The host still sends nothing from a page by itself.
- Feedback that could not be submitted or saved comes back in its card, with everything that was written.

## Changed

- What is typed between F12 and its card stands in the card's field, in the order it was typed (EDITOR-107).
- Quick search opens with Control+Space on macOS too, beside Cmd+K. Where a person has several input sources, macOS may keep that key for changing between them.
- Native programs: quick search leaves out the files git ignores, as the Java host's does, and finds them and dotfiles where the person chose to show those in a file panel (EDITOR-111). A native test that works in a directory with the system's own files (`NativeHost`) calls `Product.start` first, as a program's main does.
- `KeyAction`'s constructors take `hold` before `run`. Modules built for an older host keep working as they are, and calls that name `run` or give it as the lambda after the brackets need no change.
- Escape closes Preferences whatever was pressed before they opened. A press on a notice or on its buttons, such as its X, leaves the document in front its keys and the keyboard where it was (EDITOR-110). A notice of a program's own in `NoticePlace` does so too.
- F12's card: once files are attached, typing goes on in its text field.
- What is typed in the description of F12's card, or in a text on its picture, is kept when the field is left at once after typing over chosen text (EDITOR-106). The number and text fields have the same fix, from compose-lib.
- Windows: a report of a program that hangs or runs on has each thread's native stack as it stood at one moment. Until now the stack of a thread that ran on could be wrong or end early.
- What is selected is violet, #4A3A6E. A program that draws something not selected with `EditorColors.selection`, or with the theme's `primaryContainer` or `secondaryContainer`, sees it turn violet too.
- compose-lib is 1.0.7: code is coloured in Tokyo Night until a person chooses another theme, and blurred grounds, icons and hover tips cost less to draw. A program that names a compose-lib of its own takes that line out: the host brings it.
- Windows, native programs: the window shows 6 to 8 ms sooner, as its first fonts are opened while it is made (EDITOR-102).

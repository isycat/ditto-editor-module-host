# Host 0.45.0

## Do this when you raise the version, if your native program hands keys to `BugReporter` itself

- Ask `reports.holds(it)` before your own keys, first in the window's `onPreviewKey`: `reports.holds(it) || ...`. Without it, a key your program binds still acts while F12's card is on its way. `runEditor`, `AppWindow` and `AppDialog` do so by themselves.

## If your program has a `BugSubmitter` of its own

It works as before and sends no attached files. To send them, override the `submit` that is given `files` and say in its
answer which were not sent.

## New

- Files a person attaches to F12 feedback go to dittoSPACE with it (EDITOR-ALIGN-17). They are there as its page opens in
  the browser. A file over one of dittoSPACE's limits is not sent, and a notice names it and the limit; the rest still
  goes. Files are sent as they are: names of home directories are taken out of the report and of the program's own text
  files, not out of a person's.
- What a program attaches (`BugSource.attachments`) is sent whole. Until now a file over 128 KB was left out without a word.
- Feedback that could not be submitted or saved comes back in its card, with everything that was written.

## Changed

- What is typed between F12 and its card stands in the card's field, in the order it was typed (EDITOR-107).
- Escape closes Preferences whatever was pressed before they opened. A press on a notice leaves the document in front its keys (EDITOR-110).
- What is typed in the description of F12's card, or in a text on its picture, is kept when the field is left at once after typing over chosen text (EDITOR-106). The number and text fields have the same fix with compose-lib 1.0.6.
- Windows: a report of a program that hangs or runs on has each thread's native stack as it stood at one moment. Until now the stack of a thread that ran on could be wrong or end early.

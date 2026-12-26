# Host 0.45.0

## Do this when you raise the version, if your native program hands keys to `BugReporter` itself

- Ask `reports.holds(it)` before your own keys, first in the window's `onPreviewKey`: `reports.holds(it) || ...`. Without it, a key your program binds still acts while F12's card is on its way. `runEditor`, `AppWindow` and `AppDialog` do so by themselves.

## Changed

- What is typed between F12 and its card stands in the card's field, in the order it was typed (EDITOR-107).
- Escape closes Preferences whatever was pressed before they opened. A press on a notice leaves the document in front its keys (EDITOR-110).

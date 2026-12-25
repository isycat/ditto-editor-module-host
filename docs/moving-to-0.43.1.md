# Host 0.43.1

Faults programs found in 0.43.0, with compose-lib 1.0.4. Nothing has to change to take it.

- **Web pages: don't ship one on 0.43.0.** Its title bar could stop the page with a `ClassCastException` once the menu or the
  documents changed. Java and native programs never had this.
- Enter in quick search and in searched lists takes what was just typed, however fast it came.
- Escape empties a search, and the next Escape leaves it.
- Zooming or dragging a canvas no longer changes the numbers, sliders and colours on it. A canvas has to consume the
  changes it uses, and in the Initial pass to take a drag a number has begun.
- What a module draws over the window (`EditorExtensionHost.layer`) shows over Preferences too.
- The fields of rows with a unit after them end in one line.
- Quick search finds a file of the open directory that was opened lately once.

## Worth knowing

- **After Enter a field shows the program's value at once.** A program that takes a new value late, only after a save in the
  background say, shows the old one until then: set the value first and save after.
- **compose-lib's version comes from the host**: see the README, section 1. `com.isycat.compose:compose-lib`, the general
  module, may be named without a version too.

## New

- `DocumentContext.tell(notice, from)` and `putAway(notice)`: a document or module tells the person something over its own
  window, from any thread.

# Host 0.50.0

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

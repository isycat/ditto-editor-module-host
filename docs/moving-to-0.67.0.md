# Host 0.67.0

It takes compose-lib 1.0.68. There is nothing a program has to change.

## The status over a view

`StatusLine(onView = true)` never leaves out the state in a narrow window: the facts at the left are cut with an ellipsis before the action bar. What runs
(`jobs`) keeps its place beside them, and the facts at the right, which are numbers, are still left out whole.

## A chosen thing that is gone

A `SelectField` with `gone` has a line in the colour of warnings round it until it has the focus.

## The row under the pointer

`ItemList(onLight = { key -> ... })` hears which row the pointer is on, and null as it leaves, as `Tree` does.

## Updates

- `Updater.check()` finds nothing instead of throwing, whatever goes wrong.
- A program started by a relative path finds its own place.
- The trial run of a new version writes its answer beside the program, no longer among the system's temporary files.

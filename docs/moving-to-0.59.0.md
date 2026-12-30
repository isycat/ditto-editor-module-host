# Host 0.59.0

It takes compose-lib 1.0.57 and compose-kmp 1.13.0-31.

## The Keyboard page of Preferences

- `KeyDeclaration(heading = "Sketch")` puts a module's key under a heading of its own on the page and in the list beside it, with the program's commands
  of the same heading. Without one, all of a module's keys stand under the module's name, as before.
- Two keys of one name under one heading say under it where each acts, "In a sketch", where nothing says what they do (`explains` is empty). A program
  changes nothing for that, but `explains` tells more: what the key does, in one line.
- Where a key may act in several places it keeps a button for each, now in the same order on every row.

## The list of sections in Preferences

A section pressed in the list stays the one lit, also where the page ends before it can reach the top, until the page is scrolled. Nothing to change.

## An open sketch, drawn as dittoCAD draws it

`sketchCurve`, `sketchPoint`, `sketchRegion` and the other `sketch…` functions, `SketchMarks` for the constraints' signs and `SketchSizes` for the dimensions
(compose-lib's ditto parts) draw a sketch in the view's own pixels. They know no camera, solver or document. A program that draws an open sketch takes them in
place of its own drawing.

## Snap layouts over the maximise button

On Windows 11 a native window with the program's own title bar shows the system's snap layouts while the pointer rests on its maximise button. Nothing to
change where the bar is given `rememberTitleWindow`, as the host's own bars are.

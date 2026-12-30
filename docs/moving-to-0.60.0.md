# Host 0.60.0

It takes compose-lib 1.0.61 and compose-kmp 1.13.0-32.

## Snap layouts over the maximise button

On Windows 11 a native window with the program's own title bar tells the system where its maximise button is, for the system's snap layouts to show while the
pointer rests on it. Nothing to change where the bar is given `rememberTitleWindow`, as the host's own bars are.

## A size typed on a sketch

`OnModelText` (compose-lib's ditto parts) is the field for a size that says more than a number, and `OnModelField` takes `Dp.Unspecified` for its width: both
stand on a ground of their own and are as wide as their text. A program that draws an open sketch with `SketchSizes` gives one of them as `field`, in place
of a stopgap of its own.

## Handles for what is chosen in a sketch

`SketchHandle` (compose-lib's ditto parts) draws and drags a small bar on a chosen edge, and four arrows on a whole shape or several things. A program gives
the place and what a drag does (`SketchHandleActions`), and draws it before its `SketchMarks` and `SketchSizes`. `Resizes.across` tells the pointer's arrows
for an edge of any slant. In native Mac programs a corner now shows the system's slanted arrows, where it has them.

## A question that comes by itself

`Prompt(takesKeys = false)` takes no keyboard as it appears, so an Enter meant for other work answers nothing. Tab, F6 or a press on it brings the keyboard
to its last answer, and Enter and Escape answer from then on. A program that asks while other work goes on sets it; the others change nothing.

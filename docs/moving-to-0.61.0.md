# Host 0.61.0

It takes compose-lib 1.0.62 and compose-kmp 1.13.0-32.

## Questions over a view

A question (`Prompt`, compose-lib's ditto parts) takes the keyboard as it appears, wherever it comes from: Enter takes its last answer, Escape its first, with no
press or Tab before. Once it is answered, what had the keyboard has it again. `Prompt`'s `takesKeys`, new in 0.60.0, does nothing any more: leave it out.

Only one question stands over a view at a time, the one asked first; the others come after it in turn, and the view's notices wait until none is left. Each
document has its own, so one waiting in a tab out of sight keeps nothing back in another. Nothing to change: a program shows each `Prompt` while it is to be
answered, and may drop an order or a queue of its own. A notice of its own that goes by itself starts its time once `LocalQuestions.current?.stands` is false.

A program that shows several views in a window without the host's documents gives each its own `Questions` by `LocalQuestions`. The root of a window that takes the
keyboard while nothing else has it says so by `Modifier.standsInForKeys()`, as `routesKeys` and `keepsKeyboard` do.

## See-through panels

Preferences, Interface has "See-through panels" beside "Blur dialog backgrounds": off, panels, bars and menus are solid. Nothing to change where they are drawn by the
shared parts, or on `Ditto.colors.glass`. Dialogs that blur what is behind them stay as they are; with the blur off they are solid too. In Contrast panels are always solid.

## Sizes on a sketch

`SketchSizes` (compose-lib's ditto parts) draws a unit smaller than its number, in sums too, as `1 482.6 mm` and `90°`. A program gives the plain text and
needs no drawing of its own for it.

## A native Linux program started before its desktop

One started before a window manager ran kept the system's title bar on every window until it ended. The windows it opens later now have the program's own.
Nothing to change.

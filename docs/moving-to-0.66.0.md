# Host 0.66.0

It takes compose-lib 1.0.67 and compose-kmp 1.13.0-34.

## The design's colours and fonts

- `EditorTheme` has all of the design's colours, so a program that wants them sets none, and deletes its own copy of the list. One that does set colours
  changes only the parts whose colour it names. Floating panels and dialogs follow `panel`, no longer the title bar's `header`.
- On the web, `BrowserEditor` and `BrowserScreen` load the design's fonts themselves, as `showWebApp` does. The files of the `page` jar of `toolkit-widgets`
  lie beside the page; the browser's console says as an error which of them is missing.

## A panel that a cross closes

`PanelSpec(folds = false)` is for a panel with a cross among its `actions`, such as find and replace: it has no fold arrow and never folds.

## The eye in a panel's heading

A panel whose list can be shown in more than one way puts `PanelEye { entries }` last in its `actions`, after the plus. Its menu holds that panel's view
settings and nothing else. Ticks and choices leave the menu open. The program keeps what is chosen.

## No empty places for an arrow

- A panel's heading that has no fold arrow, as one with nothing in it, has its last button at the edge.
- A `Tree(items)` where no item unfolds (`open` is null in all of them) has no room for arrows at the left. A long `Tree(TreeRows)` asks only for the rows in
  sight, so it can't tell: the program passes `TreeRows(unfolds = false)` while none does. Without it, it looks as before.

## A closed document leaves the memory

In native programs on Linux and Windows, a view that stays could hold the modifiers of a closed one, and with them its whole document. It no longer does.
There is nothing to change. Java programs and those on a Mac use JetBrains' own Compose, where this is as it was.

## Tools whose key is held

`BarPlace.hears(event, can, onTap)` gives a bar's tools the keys of the view the bar is over. Held 280 ms, the key of a tool with a `family` or a `menu`
opens it, as holding its button does; let go before that, `onTap` gets the press. A program calls it before what else its view does with keys, and never
while a field is typed in. One that has built this itself uses one or the other, not both. The arrow keys and Enter work in a family's menu.

In a floating bar one press goes from an open menu to another. It took three.

## Names that are gone, and names of one's own

- `SelectField(gone = Option(value, name, why = ...))`: what is chosen though the options no longer have it keeps its name, with a warning sign before the
  arrow and `why` in its tooltip. It is no choice in the list, and it takes the place of a "(missing)" written after the name.
- `Field(names = ...)` with up to 12 names leaves the caret in the field while its list is open, so that any other name can be typed.
- `FloatingMenus` rest in the grey of the modes that are off, and are bright under the pointer and while open.

## Two fingers and a trackpad's pinch on the web

In a program on the host's web screen, neither zooms the page any more, and a trackpad's pinch zooms a view as far as the fingers went. Nothing changes in
the program for that.

For two fingers on a view of its own, a program puts `Modifier.pinches(onStart, onEnd) { pinch -> ... }` before the view's own gestures. `Pinch` has `at`,
`moved` and `zoom`. It hears a trackpad's pinch too and consumes that scroll event, so the view's own wheel must leave consumed events alone, or it zooms twice.
One that reads pinches itself takes that out in the same step.

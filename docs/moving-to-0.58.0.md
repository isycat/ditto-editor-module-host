# Host 0.58.0

It takes compose-lib 1.0.55 and compose-kmp 1.13.0-31.

## Title bars on Linux

- **Native programs:** a window with `ownCaption = true`, and every native editor window, draws its own title bar, as on Windows. A program that
  drew no bar where `controls` was null changes nothing; one that took null for granted on Linux uses `controls` there.
- **The JVM:** a maximised window comes off as it is dragged by its bar under every window manager, and the
  resize edges of a window with its own title bar no longer show up as windows of their own.

## Selectable text in native Mac programs

Any key pressed on Compose's own `SelectionContainer` ends a native Mac program. `SelectableText` (compose-lib's ditto parts) takes its place, with
the same modifier and content, and copies at Command+C. The host's own parts use it. Windows, Linux, the JVM and web pages keep Compose's.

## The view cube is the original one again

`ViewCube` is 120 wide, not 84, with long X, Y and Z axes, their letters and larger names. A program that keeps other things clear of the cube by a number
of its own takes `ViewCubeSize` for it, or panels and buttons lie over the cube.

`CubeSpot()` without a place puts the cube at the view's top right. A program that names or keeps a place sees no change.

## Keys are drawn as keys

A shortcut in a menu and in a tooltip stands on rounded tiles, one a key, as in Quick search. A program changes nothing: its menus are a little wider
where they have keys. Other words at a row's end stay plain text. Shortcuts in a tooltip's text, a setting's description and its note are found and drawn
the same way; a key alone at a tooltip's end needs two spaces before it, "Play  (Space)".

A program's own sentence with keys in it takes `KeyedText` (compose-lib's ditto parts) in place of `Text` or `Label`; `keys` names those that could be other
words too, such as Tab.

## A menu of its own for a row of a menu

`MenuItem(menu = { entries })`, also in a `Mode`'s menu: what can be done with the thing the row stands for, as rename or remove. It opens over the menu on
a right press, by a rested finger, the Menu key or Shift+F10.

## Long lists in a scrolling panel

A press on a row leaves it under the pointer: a list longer than its panel threw it to its end. Up and Down keep the chosen row in view in a `Tree` without
`lazy` and in a `NestedList`. Nothing to change.

## Jobs in the status line

A job's name leaves the status line as it ends or is stopped, and stays under Earlier in the list. A failed one stays until it is dismissed or
tried again.

## An app as one program

`singleFileTask(home = ".acme")`, or the command's `--home .acme`, makes the program unpack into `~/.acme/apps` instead of beside itself. Its first
start removes the version an earlier one unpacked beside it. The app's own cache, crash reports and temporary files there stay, for the app to move
or delete. A program that names no home changes nothing. More in `single-file.md`.

# Host 0.58.0

It takes compose-lib 1.0.54 and compose-kmp 1.13.0-31.

## Title bars on Linux

- **Native programs:** a window with `ownCaption = true`, and every native editor window, draws its own title bar, as on Windows. A program that
  drew no bar where `controls` was null changes nothing; one that took null for granted on Linux uses `controls` there.
- **The JVM:** a maximised window comes off as it is dragged by its bar under every window manager, and the
  resize edges of a window with its own title bar no longer show up as windows of their own.

## Selectable text in native Mac programs

Any key pressed on Compose's own `SelectionContainer` ends a native Mac program. `SelectableText` (compose-lib's ditto parts) takes its place, with
the same modifier and content, and copies at Command+C. The host's own parts use it. Windows, Linux, the JVM and web pages keep Compose's.

## The view cube starts at the top right

`CubeSpot()` without a place puts the cube at the view's top right. A program that names or keeps a place sees no change.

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

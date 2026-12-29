# Host 0.58.0

It takes compose-lib 1.0.52 and compose-kmp 1.13.0-30.

## Title bars on Linux

- **Native programs:** a window with `ownCaption = true`, and every native editor window, draws its own title bar, as on Windows. A program that
  drew no bar where `controls` was null changes nothing; one that took null for granted on Linux uses `controls` there.
- **The JVM:** a maximised window comes off as it is dragged by its bar under every window manager.

## Selectable text in native Mac programs

Any key pressed on Compose's own `SelectionContainer` ends a native Mac program. `SelectableText` (compose-lib's ditto parts) takes its place, with
the same modifier and content, and copies at Command+C. The host's own parts use it. Windows, Linux, the JVM and web pages keep Compose's.

## The view cube starts at the top right

`CubeSpot()` without a place puts the cube at the view's top right. A program that names or keeps a place sees no change.

## Jobs in the status line

A job's name leaves the status line as it ends or is stopped, and stays under Earlier in the list. A failed one stays until it is dismissed or
tried again.

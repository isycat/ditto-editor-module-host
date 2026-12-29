# Host 0.58.0

It takes compose-kmp 1.13.0-30.

## Title bars on Linux

- **Native programs:** a window with `ownCaption = true`, and every native editor window, draws its own title bar, as on Windows. A program that
  drew no bar where `controls` was null changes nothing; one that took null for granted on Linux uses `controls` there.
- **The JVM:** a maximised window comes off as it is dragged by its bar under every window manager.

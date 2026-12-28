# Host 0.48.0

## Escape closes popups

An Escape that neither the content of a window nor the window's keys used now closes the popup opened last, as in Compose's own
windows (EDITOR-183): each of the host's windows, the JVM's and the native ones on Linux, Windows and macOS, feeds it to what
goes back in it. It is on every focusable `Popup` with `dismissOnBackPress`, the default.

- `PickerGrid(onEscape = { close(); true })` round a popup of the program's own is no longer needed, and still works.
- One press closes one popup, of the window it is pressed in. A dialog under a popup stays, and the next Escape closes it.
- On the JVM the window's keys come first: a document in front whose `keyLeft` takes Escape keeps it from the popup, where a
  native window's popup has it. Such a document leaves Escape while its popup is open.
- Native programs on Linux and Windows take compose-kmp 1.13.0-23 with the host.

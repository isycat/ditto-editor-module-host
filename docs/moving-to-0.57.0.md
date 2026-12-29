# Host 0.57.0

It takes compose-lib 1.0.50.

## The key that renames

Headings of panels and sections, lists and trees of the design rename by the key the person has for Rename (`EditingCommands.RENAME`), and
their menus write that key; until now each heard F2 alone. In the host's windows a program changes nothing for it. A window that a program
makes itself, outside `EditorWindow`, provides `LocalRenameKey` with `rememberRenameKey(keymap)`.

## From one menu to the next

With a menu open, other menu buttons and dropdowns light up and open with one press. Every other press beside a menu, dropdown or popover
only closes it, on purpose. A program's own menu button does the same with `Modifier.opensMenu()` around it, pressed with `pressable`.

## One number for the host and all it brings

`com.isycat:ditto-versions` is a Gradle version catalog with every module of the host, compose-lib, Compose and Skia at the versions this
host was built and tested on. See the README, section 1, "One number for all of it".

Nothing has to change to take this host. A program that moves to the list:

- adds `versionCatalogs { create("host") { from("com.isycat:ditto-versions:0.57.0") } }` to its `settings.gradle.kts`;
- names `host.editor.module.frame`, `host.compose.lib.ditto` and so on in its build scripts;
- takes its own lines for the host, compose-lib, Compose's own build and Skia out of its catalog.

From then on one number changes with a new host. A program can still give one thing another version, `version("compose-lib", "…")` after
`from(…)`.

## A press held still lists what overlaps

`HeldPress` keeps the list, `Modifier.heldPress` hears the press and stands after the view's own gestures, and `HeldList` draws the list in the
same box as the view. A program gives what lies under the pointer, each an `UnderPress`. A view that hears its presses itself calls `open`,
`letGo` and `close` on it. `NodeGraph` does it by itself.

## Symbols are picked at the field

A `Field` or `TextArea` given `FieldCaret(SymbolPicks(…))` has a smiley at its end that opens its symbols in a small popup at the field, as an
emoji picker does. The keyboard stays in the text.

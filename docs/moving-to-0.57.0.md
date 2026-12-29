# Host 0.57.0

It takes compose-lib 1.0.50.

## The key that renames

Headings of panels and sections, lists and trees of the design rename by the key the person has for Rename (`EditingCommands.RENAME`), and
their menus write that key; until now each heard F2 alone. In the host's windows a program changes nothing for it. A window that a program
makes itself, outside `EditorWindow`, provides `LocalRenameKey` with `rememberRenameKey(keymap)`.

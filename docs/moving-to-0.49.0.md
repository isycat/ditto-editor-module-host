# Host 0.49.0

## Panes that start closed, and a command for the bottom one

- `EditorProgram(closedPanes = { editor -> if (editor == "environment") emptySet() else setOf(Pane.BOTTOM) })`: which panes are closed in
  each editor until the person opens them (EDITOR-194). What the person opens or closes is kept for each editor, and "Reset layout"
  (`Docks.reset`) closes them again. In a layout an older host saved, a pane the person had not hidden counts as not chosen, so it starts closed too.
- `Command.BOTTOM_PANELS` shows or hides the bottom pane, as `Command.LEFT_PANELS` the left one. It has no key and isn't in
  `Command.STANDARD`: a program that wants a key for it adds it to its commands with one.
- The menu has "Hide the bottom panels" or "Show the bottom panels" where panels dock there, and quick search finds it. A program with a
  `menuOrder` of its own places `HostMenu.bottomPanels` where it wants it.
- A panel dropped on, moved to or docked back into a closed pane opens that pane. It went out of sight before. A program that moves
  panels by `Docks.moveTo` or `Docks.attach` and wants the pane closed calls `showPane(pane, false)` after it.
- A program that draws `Docks` itself sets `Docks.closedPanes`.

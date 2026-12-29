# Host 0.49.0

## Unsaved work is offered back whatever the next run's process id

A killed run's work was neither offered nor safe where the next run got its process id, as happens in Wine: the new run took it for its
own, wrote over it and deleted it as it quit (EDITOR-188). A run's name, which names its directory under `recovery` and ends its log
file's name, now has a random part after the process id, `4312-9f1c…`. Work kept by older hosts is still offered. A program changes nothing,
unless it reads the process id out of those names.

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

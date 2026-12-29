# Host 0.49.0

## Unsaved work is offered back whatever the next run's process id

A killed run's work was neither offered nor safe where the next run got its process id, as happens in Wine: the new run took it for its
own, wrote over it and deleted it as it quit (EDITOR-188). A run's name, which names its directory under `recovery` and ends its log
file's name, now has a random part after the process id, `4312-9f1c…`. Work kept by older hosts is still offered. A program changes nothing,
unless it reads the process id out of those names.

## Enter reaches the view after a tool was clicked

A tool clicked in an `ActionBar`, `ToolStrip` or `ToolButton` kept the keyboard, and its button took Enter as a press of its own, so a
document's `keyActions` bound to Enter weren't heard (EDITOR-193, with the compose-lib after 1.0.15). The keyboard now stays with the
view; Tab still stops at the tools. A program changes nothing. Compare `Key.code` with `KeyCodes`, never Compose's `keyCode`: in a page
that is the browser's own number.

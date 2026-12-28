# Host 0.49.0

## Start page, rulers, pairs of numbers and the status line (EDITOR-185, the compose-lib after 1.0.15)

- `HostStart(beside = …)`: the tiles and the version number give way to the panel beside them. A program that left room for its panel
  itself takes that out again. With less than 280 px left for the page, the panel lies over it as before.
- `Preset(badge = DittoIcons.Extension)` puts the small round mark on the tile of a plugin's preset.
- `PairField` keeps both numbers whole in a narrow panel: its name gives up the room it doesn't need, and where that is not enough the
  numbers go on the line under it. A program changes nothing. Any `NumberField` that is still too narrow cuts its number and keeps the
  unit: "123… mm", with all of it in a tooltip.
- `StatusLine(onView = true, bar = place)` takes the `BarPlace` of the view's `ActionBar`: facts that would lie under the bar are left
  out, the last first. Without `bar` nothing changes.
- `Rulers` leave out a number that doesn't fit at their end.

## The Keyboard page

- `EditorProgram.without` holds for settings that the program makes first and passes in, too: the page no longer lists those commands,
  and no key runs them. The host takes them out with `Keymap.leaveOut`.
- In a window too narrow for three keys and "Everywhere" beside a command's name, the keys and where they act stand on a line under it.

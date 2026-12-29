# Host 0.48.0

## Chips on a page (compose-lib 1.0.14)

A page's filter chips are Material 3's (EDITOR-ALIGN-26): 32 high, 12 px corners, round while on, with the check in the icon's
place. A page puts them in compose-lib's `DittoPage { … }`, 8 px apart; everything else in it is at the standard size, 40 high, and
chips beside a field are centred on it. A dialog's own chips stay 40, those in compact views are 32 (below), and those in narrow windows are as before.

## Texts say "type", never "kind"

The host's own messages do (EDITOR-ALIGN-26): "no type of file Notes opens takes it". A program's own texts are its own to change:
`NamedThing.kind`, names of its file types, labels of its settings.

## Tabs and panes

- Home in the title bar is a tab again (EDITOR-ALIGN-32, compose-lib 1.0.15): its icon alone, right before the first document's, drawn and
  marked as every tab is. A program changes nothing. A test finds it by its role `Tab` and its name, "Start".
- `EditorProgram.onNewTab` says what the plus after the tabs opens, apart from New (EDITOR-ALIGN-33). A program whose New makes a document
  at once and whose plus shows its start sets `onNewTab = { it.showStart() }`. Without it the plus does what New does; `newTab = false`
  still takes it away.
- A document's icon on its tab is in its kind of file's colour, the one `FileIcons.of` gives for it, as in lists of files. A program
  that sets `FileIcons.of` changes nothing; a tab that shows its icon alone keeps the bar's colour.
- `EditorProgram.codeDockSizes`: the panes' sizes while a document that a panel designs shows as its code. What a person drags is then
  kept for design and code apart. Without it both share `dockSizes`, as before.
- `AddMenu` in a panel's own top row is as large as the row's other buttons. A row of a module's own over a panel says so with
  `InPanelHeading { … }`.
- `EditorColors.playTint` is `#2E7D5B`, the frame the design draws round a running game.

## Buttons in panels' headings, and empty panels (compose-lib 1.0.15)

- Every button in a panel's heading, the fold arrow included, is 32 with an icon of 18 (EDITOR-ALIGN-30), whatever `size` it asks for.
  So the same button stands in the same column in every panel that folds. A `Section`'s heading keeps its small ones of 20.
- The corner triangle of a button that opens a menu is clear of the icon at every size.
- One press anywhere on a `Panel`'s heading folds it, as it is let go; 8 px of movement carry it instead. In a `PanelArea` a name with
  `PanelSpec.onRename` is typed anew by F2 while the panel has the keyboard, or by "Rename" in the heading's menu, which stands there
  unless the program's own entries have one. A slow second press does it only where there is nothing to fold.
- A `Panel` with nothing in it is only its heading, without the fold arrow, whose place stays free so that the buttons keep their
  column. An open one finds that out by itself. A program whose list can be empty says so by the new `empty` of `Panel` and `PanelSpec`,
  or a folded one keeps its arrow; it then opens with its first item. With an `EmptyState` in it a panel is not empty.
  In a `PanelArea` a height given by hand comes back with its content.
- Swap, expand and close of a `SecondView` are as large as the buttons of every panel's heading.
- `EmptyState`: a text alone is regular and quiet. With `about` it is the semibold title over that line. Its action is the light pill.

## The compact size is 32, not 28

Rows, fields, choices, icon buttons, chips and searches in panels, title bars, settings rows and lists are 32 high in every program
(EDITOR-ALIGN-27). The standard size stays 40, a menu's rows 32, a list's pieces 36, and narrow windows are as before.

- The heights come with compose-lib: a program sets none of its own. A panel, a popup or a row laid out for controls of 28 needs a
  look, and a number of 28 written beside them is better `Ditto.sizes.control` or `Ditto.sizes.row`.
- `Metrics.rowHeight` and `Metrics.fieldHeight` are 32.
- `IconButton(size = …)` takes the nearest of the design's sizes, 20, 32 and 36: 32 is the ordinary button now, where it was the tool
  of 36.
- The column of side tabs stays 40 wide, with 4 at each side of its buttons of 32.
- Column names of a `Table` are 32 high (they were 24), and settings in a menu stand 4 apart.

## A changed value has a line, not a dot

In every `PropertyRow`, `FieldRow` and `AxisField` (EDITOR-ALIGN-28) the name of a changed value is brighter and medium, and a line of
2 by 16 in the new colour `Ditto.colors.changed` stands 12 left of it, which is the panel's own edge. Names no longer move, and a value
taken from a parent or the project (`back`) has the line too. A program draws none of it. Its panels keep 12 (`Metrics.panelPadding`) at
their sides, and nothing that clips closer than that round the rows, or the line is cut off.

## "Restore defaults" at a page's end

What puts a page of settings back was "Reset this page" at its top. It is a text button under the page's last row now, there only while
something on the page is changed (EDITOR-ALIGN-28). Pages made with `PreferencesPage.of` have it with no change; tests that look for the old
words need the new ones. `PreferencesPageHeader`, for pages drawn by hand, is deprecated.

## Escape closes popups

An Escape that neither the content of a window nor the window's keys used now closes the popup opened last, as in Compose's own
windows (EDITOR-183): each of the host's windows, the JVM's and the native ones on Linux, Windows and macOS, feeds it to what
goes back in it. It is on every focusable `Popup` with `dismissOnBackPress`, the default.

- `PickerGrid(onEscape = { close(); true })` round a popup of the program's own is no longer needed, and still works.
- One press closes one popup, of the window it is pressed in. A dialog under a popup stays, and the next Escape closes it.
- On the JVM the window's keys come first: a document in front whose `keyLeft` takes Escape keeps it from the popup, where a
  native window's popup has it. Such a document leaves Escape while its popup is open.
- Native programs on Linux and Windows take compose-kmp 1.13.0-23 with the host.

## The view's corner makes room for tall panels

With `OverPanelColumn` (EDITOR-ALIGN-31) the `bottom` slot at the right, where a view's eye and cube stand, moves beside the panels as
soon as they ask for more height than there is above it, and the panels then go down to the column's end. It moves back when they fit
again. A program changes nothing; what it keeps clear of the slot by a number of its own can go.

- At the left the slot stays under the panels, as before: status text stands there.
- Too tall together, the panels share the height evenly. A short or folded one takes what it needs and leaves the rest to the others,
  and none that asks for more gets less than a heading and three rows. Where that doesn't fit either, they scroll as one.
- A `panel` that draws its element with `weight(1f, fill = false)` keeps doing so. Each stands in a column of its own now, so `zIndex` on
  the element no longer lifts it over the other panels; the one being carried (`OverPanels.moving`) is lifted for it.

## The file picker blurs the window behind it

The picker a window draws over its content lets the window through blurred, as every dialog does; in 0.47.0 it was see-through and
sharp (EDITOR-187). A program changes nothing.

# Host 0.48.0

## Chips on a page

A page's filter chips are Material 3's (EDITOR-ALIGN-26): 32 high, 12 px corners, round while on, with the check in the icon's
place. A page puts them in compose-lib's `DittoPage { … }`, 8 px apart; everything else in it is at the standard size, 40 high, and
chips beside a field are centred on it. A dialog's own chips stay 40, those in compact views are 32 (below), and those in narrow windows are as before.

## Texts say "type", never "kind"

The host's own messages do (EDITOR-ALIGN-26): "no type of file Notes opens takes it". A program's own texts are its own to change:
`NamedThing.kind`, names of its file types, labels of its settings.

## Tabs and panes

- A document's icon on its tab is in its kind of file's colour, the one `FileIcons.of` gives for it, as in lists of files. A program
  that sets `FileIcons.of` changes nothing; a tab that shows its icon alone keeps the bar's colour.
- `EditorProgram.codeDockSizes`: the panes' sizes while a document that a panel designs shows as its code. What a person drags is then
  kept for design and code apart. Without it both share `dockSizes`, as before.
- `AddMenu` in a panel's own top row is as large as the row's other buttons. A row of a module's own over a panel says so with
  `InPanelHeading { … }`.
- `EditorColors.playTint` is `#2E7D5B`, the frame the design draws round a running game.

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

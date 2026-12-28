# Host 0.47.0

## The drawn file dialog is the default

Open file, Open directory, Save as and attaching files to a bug report ask in the ditto file picker, drawn in the window in use,
on every desktop (EDITOR-ALIGN-18). A program changes nothing for it, whether it runs by `runEditor` or makes its `EditorSession`
itself, and its modules' `LocalFileDialogs` ask there as well.

- What a program may add: `runEditor(files = FilesInWindow(places, projects, icon))`, now on the JVM and native alike, gives the
  picker its places, project directories and file icons. A window of its own is given them as before.
- The system's own dialog comes only where no window can draw one: while the program has no window open or none in sight, where
  nothing in the window composes `WindowFileDialogs` (every window of the host does), and while a dialog with less than
  560 × 400 of room keeps every other window from input. Asked for by a program, `SystemFileDialogs` is the system's still, and
  `LocalFilesInWindow provides null` has a window use it.
- While the picker asks, the window's keys are its: no command of the program runs behind it.
- Save as on a document that writes its own files (`snapshot()` null), has no file and isn't `untitled`, as a new one with nothing
  changed, calls `saveAndWait(file)` with the file chosen. Before, it called `saveAndWait()` and the file chosen was lost. One that
  doesn't take a file says that it saves to its own file alone.
- `SystemDialogs` is called `WindowDialogs` now, as that is what it does. The old name works, and is deprecated. A program that
  gave the host's session `HostDialogs` of its own to have the picker drawn can drop them.
- A program that makes windows of its own and composes `WindowFileDialogs` in them may say more of each with `FileWindow`: whether
  it keeps other windows from input, whether it is in sight, and how it comes to the front.

## Dialogs and lists as the design has them (compose-lib 1.0.12)

- What a dialog holds of its own has the standard size, 40 high: its fields, choices, buttons and foot (EDITOR-ALIGN-25). Rows of
  settings, menus, trees and files in it stay 28. It holds in `Dialog`, `DialogFrame`, `ListDialogFrame` and in the windows
  `LocalFrameWindows.current.Dialog` opens. A dialog of a program's own fixed height may need more of it. `DittoSized(DittoSizes.Standard)`
  gives the size to a window a program makes itself, and `DialogRow(name) { … }` is a dialog's field with its name before it.
- `ListDialogFrame`: a dialog with a list at its left, as Open, Save and Export: list, work, and head and foot each on a ground of
  its own (EDITOR-ALIGN-19). `DialogKinds` is the list of what can be exported, in a `listWidth` of `DialogKindsWidth`.
- `TabularList` and `GroupedTabularList`: rows with columns to pick from, sorted by a press on a column's name and picked by a
  drag from beside them. `Table` is for values that are edited: it picks cells, by a drag, Shift and Control, and has the rows'
  numbers with `numbers = true`.
- `ViewLabel`: a few words on a thing in a view, solid and of one size at every zoom.
- Quick search has its keys as caps in a column before what each thing is, and lines round its rows (EDITOR-174). What Enter does reads
  "run", "open": a program's own `SearchResult.verb` says "open", and no longer "opens". Those words are translated anew.
- `Section`: its buttons stand before its arrow, and its icon 14 from its name (EDITOR-180).
- `SearchMenu` opens with its first entry lit, so Enter runs that one at once (EDITOR-180).
- `ItemList` can be asked for one column, `PickerGrid` is gone through by the arrow keys, and `rememberCarry()` lets a program drive a
  drag of its own, with `CarryFace` for what is seen of it (EDITOR-180).
- `FileKind` without endings is a project's directory in Save as, and `FileKind(about)` says what a kind is.
- Escape closes `PickField`'s popup once its search is empty. A popup of the program's own round a `PickerGrid` is not closed by it in
  a window yet: pass `PickerGrid(onEscape = { close(); true })`, which hears Escape once the search is empty.
- compose-lib's own `Splitter` and `Split` draw their line unless told `line = false`.
- `Preferences` searches for words put in just as its search gets the keyboard; they were at times left out.
- `SettingsSection(note)`: a line between a section's heading and its settings (EDITOR-176).
- `PropertyRow(back)`: the round way back of a value that is set over one from elsewhere, named after where that is (EDITOR-168). A
  dialog that `deletes` has its answer outlined.
- `NestedList` and `ItemList` name a row where it stands: `naming` says which, `onName` hears the name, or null where it stays.
  `ColourField` with a `LightColour` takes colours brighter than white, shown as "#FF8000 ×4", and `LightColourField(opacity = true)`
  has an opacity (EDITOR-178).
- `GraphNode(names)`: the room names have beside their fields (EDITOR-179).
- Icons: `DittoIcons.Key`, `Android`, `Rotation3d`, `MoreVert`. A document tab's icon is 16.

## New

- `EditorProgram.menuOrder`: the program's whole menu in its own order (EDITOR-173). It is given the host's rows as a `HostMenu`,
  each by its name, and puts them among its own and in menus of its own: a Help that holds `shortcuts` and `about`, or its own
  menu of what was opened lately in place of `recent`. `HostMenu.program` has the entries of `menu`, `panels` those of the View
  menu. What is null on a platform is left out with `listOfNotNull`, and a line with nothing before or after it goes by itself. A
  row the program leaves out keeps its key, and quick search still finds it. A program that gives none has the menu it had.
  `MenuItem.shownAs(label, icon)` shows a row under an icon or a name of the program's own, as `host.new.shownAs(icon = …)`; quick
  search lists it once.
- `Command.QUIT` (EDITOR-175): Cmd+Q on macOS. Elsewhere it has no key by itself, as a module may have Ctrl+Q for something else. A
  program that wants Ctrl+Q beside Quit says `standardKeys = mapOf(Command.QUIT.id to listOf(KeyChord(KeyCodes.Q, control = true)))`,
  which is Cmd+Q on macOS. It asks about unsaved work first. Web pages do not have it.
- `EditorProgram.shortcuts`: what a program's keyboard shortcuts list, as `ShortcutGroup`s of its commands, its keys and what the
  mouse does (EDITOR-166). It stands in place of the host's list, so it names the host's commands it wants there too; `HOST_SHORTCUTS`
  has the host's groups, to put some of them in. Modules' lines come where a group has `ShortcutRow.Given`, or first in it. A
  program that gives none shows the host's list, as before. The shortcuts are a dialog over the window in use now, with the search in
  its heading, and no window of their own.
- `ShortcutGroup` and `ShortcutRow` are in `com.isycat.editormodule.host` now. A program that made rows changes its import; the
  frame's names stay for the types alone.
- `HostDocuments.recentKept` and `recentDirectoriesKept`: what was opened lately with what is no longer there, marked `missing`
  (EDITOR-171). The start page shows those with Find it and Remove (`findRecent`, `forgetRecent`, and the same for directories).
  `recent` and `recentDirectories` have those still there alone, as before. What is on a drive that is away stays in the list, and
  is in `recent` again once the drive is back (`lookForRecent`). A program that makes its start page's `RecentDocument`s itself reads
  `recentKept` for them.
- `EditorDocument.coversWindow`: a program's own page that covers the panels and the status line too, as its project's settings,
  and as Preferences do (EDITOR-167). The panels stay as they were behind it, and what it covered is in front again as it closes.
- `NamedThing(kind)`: a word for the sort of thing a panel shows, as "Maths" for a node, quiet at the right end of the panel's
  heading, before its buttons (EDITOR-149). A thing held beside it (`HeldThing`) has its own, shown while it is chosen. The word is
  given translated. `about` stays the heading's tooltip.
- `SystemClipboard.picture()`: the picture on the clipboard as a PNG file's bytes, null where it holds none, on every desktop,
  native and JVM (EDITOR-140). A web page reads its own clipboard, as before. It asks the program that copied the picture,
  which may take a moment with a large one, so call it as the person pastes and not to find out whether there is one. A
  copied file that is a picture is in `SystemClipboard.files()`.
- Native macOS programs take files dropped on their windows, from Finder or another program (EDITOR-159), as Linux and Windows do:
  they go to the document in front where it takes them (`EditorDocument.dropPatterns`, `dropped`), or else open. Nothing to do.
- Native Linux programs: a long text or file list that another program hands over in parts can be pasted. It was read as a few
  stray bytes or as nothing.
- `Icons.Function`: the design's fx (EDITOR-150).
- `NamedThing` needs no icon: `NamedThing("Sparks")` is headed by its name alone (EDITOR-151). What makes one with an icon compiles
  and runs as before. `NamedThing.icon` may be null now, which only a program that reads it has to handle.
- `PanelAction(name) { … }`, without an icon, is a button in words in the panel's heading; it takes `enabled` and `menu` too
  (EDITOR-156). `PanelAction.icon` may be null now, which only a program that reads it has to handle.
- `DockLook.sideTabs = true`, set as a program starts: the bottom pane's tabs are icons in a column down its left edge, or down
  each half's where it is split, with the names as tooltips (EDITOR-ALIGN-21). A panel alone in its half has no tab: its icon
  begins its top row, the panel is dragged by it, and a right click on it opens the tab's menu. The other panes keep their tabs on
  top. It is off by default.
- `EditorPanel.topRow(place)`: a panel's own top row, as a path and a search, which the host draws over the panel's content, 34
  high and with 6 between what stands in it. A panel that draws such a row in its `Content` moves it there, so that with side tabs it
  is the only row above the content, and has the panel's icon and its `headingActions` in it. `Modifier.weight(1f)` on a spacer
  takes what follows it to the right end. It shows wherever the panel is docked, and in a window of its own.
- `EditorPanel.loneTab = false`, in a program with `EditorProgram(loneTabs = true)`: a panel that is a fixed part of its editor has no
  tab while it is alone in its dock, and the other lone panels keep theirs (EDITOR-ALIGN-21). Its `namedThing` heads it in place of
  that, by icon, name and kind, with its `headingActions` at the end; without one, `loneTitle = true` puts its title there, and else
  nothing stands over it. It has its tab beside another panel, folded, and while it has `heldThings`. True by default.
- A program that draws its panels with `DockedPanels` itself calls `PanelTopRow(docks, panel)` over each one's content. One on the
  core without the frame draws `Docks.topRow(panel)`, and says in `DockGeometry.columns` which docks have their tabs at the side.
- `DockLook.bottomUnderLeft = true`, set as a program starts: the bottom pane runs under the left one too, from the window's left edge,
  and not under the right one (EDITOR-ALIGN-21). Off by default. A core program that draws its docks itself says so in
  `DockGeometry.bottomUnderLeft`.
- `EditorProgram(dockSizes = { editor -> DockSizes(left, right, bottom) })`: how large the panes are until the person drags them, for
  each kind of document. A saved layout holds the sizes that were dragged and no others. One that an older host saved held them all: those
  that are 320, 370 and 230, what the left, right and bottom panes began with, count as not dragged. `DockSizes(leftSplit, rightSplit,
  bottomSplit)` say in the same way what share the first half has of a pane that two panels share, as 0.52 of its height.
- A double click on the edge between docked areas puts them back to these sizes. A program that draws its docks itself has
  `Docks.resetSize(pane)` and `Docks.resetSplit(pane)` for it.
- `PanelTopRow` ends with a line across the panel, 1 high, so a program's row needs none of its own. `EditorPanel.topRowLine = false`
  leaves the line out, for content that parts itself from the row, as a map on a ground of its own.
- The toolkit's `ScrollColumn` shows that there is more by the design's fade and arrow, and by its scrollbar where the content is longer
  than three heights; nothing to change. `ListScrollbar` is the design's scrollbar. A list that may end sooner fades too once it stands in
  compose-lib's `ScrollHints(list) { LazyColumn(…) }` in place of the box, without `ListScrollbar`.
- `ConsoleView(log)`, kept by a panel, gives the console's levels, filter and bin to the panel's top row (EDITOR-ALIGN-21):
  `topRow(place) = { ConsoleTopRow(view) }`, and `ConsolePanel(view, …)` in its `Content` is the messages alone. Under 600 wide the
  filter is a button that opens the field. `ConsolePanel(log, …)` draws them over its messages, as before.
- The toolkit's `Splitter` is one line, 1 wide where it was 2 of ground, and so are the edges between the docks; 8 take the pointer as
  before. Nothing to change.
- `HistoryPanel`'s rows, and the console's, are the pieces of the design's lists, 2 apart. Nothing to do.
- `WidgetPlatform.grabPointer`: the pointer over what is carried, an open hand on web pages and the pointing one elsewhere.
- `PanelSide.LEFT_LOWER`: a module's panel docks under what docks on the left (EDITOR-155). A `when` over every side needs a branch
  for it.
- The frame draws a Design and Code switch over each document a panel designs (`EditorPanel.designs`), in both states, 16 from the
  top right of the middle (EDITOR-155). A program or module that draws one of its own there removes it. A panel with tools over what
  it designs says how high they are with `designTop(place)`, and the switch stands below them.
- `PanelPlace.inDesign(document)` says whether a document is in design or shows as code, and `EditorPanel.showsBeside(front, place)`
  is asked with the place, so that a panel shows beside the design alone, or the code alone. `showsBeside(front)` holds without it.
- A program on the core without the frame draws its own switch, or none: `HostDocks.designs(document)` says whether there is a
  choice, `designerOf(document)` what is chosen, and `design(document, design)` chooses.
- Under 600 wide (EDITOR-129): a program whose window or page opens narrower than that has the design's sizes for a phone, whatever
  the device. The title bar then shows the open document, with the others behind it, and undo and redo stand in a bar at the foot.
  The frame does it by itself; `InterfaceLook.touch` says so to a program that draws parts of its own.
- Preferences under 600 wide show the list of pages first, then a page in its place (EDITOR-129). The arrow over the page, Back and,
  on a web page, the browser's or the phone's own Back return to the list. The Keyboard page has a command's name above its keys
  there. A program's own settings pages give a field `Modifier.asSettingWide()` in place of `.width(settingWidth)`, both compose-lib's:
  it then has the whole width below its name. A program that shows `PreferencesContent` itself may say with `listed` and `onListed`
  which of the two is seen.
- `NumberField` writes a space between the thousands of a number that is only looked at (EDITOR-142). What is typed over or copied
  stays a plain number. `thousands = false` turns it off, for pixels, ports, years and seeds; a field in `px` has none anyway.
  `readableNumber(value)` writes the same in a program's own text, and `parseNumber` reads it. The space is a no-break one, U+00A0,
  which a test that compares such a text has to expect.
- `AxisField(name, x, y, z)`, three number fields in the design's row, each an `AxisNumber`: a scrub, a typed number and Escape are
  each one step to undo (EDITOR-143).
- `ReferenceRow(goIcon, iconColor)`: a sign of the program's own for the way to what is referred to, and the colour of its kind;
  `NumberField(stepped)`: a wide range is dragged by its step (EDITOR-147).
- `PreferencesPage.of(aside)`: what a thing picked on the page is set by, in a panel at the right of it while one is picked
  (EDITOR-ALIGN-20). The page's column stays where it is, and a press anywhere else or Escape puts the panel away. Rules in an
  `ItemList` stand in columns where they fit. `Looking` and `Modifier.lookedAt()`, compose-lib's, do the same in a place of a program's
  own where something is picked only to see its details.
- `Setting.note` writes a setting's help out under it. A setting's `about` is its tooltip, which is enough for nearly all of them: the
  note is for help that costs something when it isn't read, or without which the setting can't be filled in.
- `ProgramAbout.line` may be empty and then leaves no gap, on the start page and in About.
- `HostStart(presetsName)`: one heading over all presets, as "New from a preset", with each group under a small name (EDITOR-164).
- `PanelSpec(iconColor)`, compose-lib's: the colour of a docked panel's icon where it says its kind (EDITOR-164).
- `Tree(gap)`, compose-lib's: the room between two rows, 1 without it (EDITOR-165). The design draws some programs' trees 1 apart,
  as the host's Files, and others' touching: those give `gap = 0.dp`. A program's own boards say which.

## Fixed

- A native Linux program could crash as it quit after a plugin's Java editor was shown (EDITOR-181): the graphics driver cleaned up
  while Java still drew. Work was saved by then. `runEditor` ends well now, with nothing to do. A program that starts a JVM through
  the module bridge and ends by itself after `runWindow` calls `toolkit.shell.ProgramEnd.now(status)`, of toolkit-shell, in place of
  `exitProcess(status)`. It ends without delay whatever Java does, and what was registered with `atexit` is then left out on Linux and macOS.
- `programDirectory()` asked from a plugin's library on Windows is the program's directory, as on Linux and macOS (EDITOR-177). It
  was the plugin's own, so its spell checker found no word lists. The plugin is what has to be built with this version.
- A name typed in a tree, a table or a panel's heading has the text keys (EDITOR-145): Delete takes a letter, and no longer the
  chosen thing.
- A document that keeps itself composed (`keptComposed`) shows its designing panel too, where a panel designs it (EDITOR-155). It
  always showed as code. Turned to design, it stays as it was left.
- `CHANNEL_ACCENTS`' fourth colour, W's edge, is the design's quiet text, `#A9A7C1` (EDITOR-152).
- A native Linux program whose connection to the X server breaks says so in one line as it ends. It ended without a word.
- In the shortcuts window a gesture has its key caps in every language (EDITOR-158): a part between commas that is one cap in
  English, as "Right click", is one in any translation. Inside a longer part, "Drag from empty space", the mouse's words are found by
  their translation. The host ships German ones; for other words or languages, a program translates "Drag", "Right click" and so on in
  its own .ftl files with the context "a mouse gesture".
- Web pages on Linux and Windows: Alt with a letter, digit or sign is heard while a text field or code has the keyboard, by the
  program's commands and by what a document or field hears itself (EDITOR-157). It was lost. It holds wherever `EditorTheme` is,
  with or without the frame, and a key that is taken is kept from the browser. AltGr, Option on a Mac, and Alt with the number
  pad's digits on Windows type as before. In `onKeyEvent` such a key has no browser event of its own.

## Changed

- A plus stands after the tabs and does what New does (EDITOR-175). A program whose tabs open from elsewhere, as an IDE's from its files,
  turns it off: `EditorProgram(newTab = false)`.
- The menu and the Keyboard page say "Preferences", without dots, and keys are written "Del" and "Esc" as on the design's key caps
  (EDITOR-175). On macOS Delete stays "Delete". A program with languages of its own translates "Preferences" again, and "Del" and "Esc"
  with the context "a key"; the host ships the German ones. The keymap's files say "Delete" and "Escape", as before.
- The View menu lists the panels that can show now, and no greyed ones of documents that are not open (EDITOR-173). A test that looks
  for a greyed one finds none.
- Preferences: the Keyboard page is the second, after the first of the program's own (`EditorProgram.pages`), which is General in
  most; the rest of the program's follow it (EDITOR-173). It came after all of them.
- Quick search names the key of a command in a menu inside the menu too.
- Preferences' key is Ctrl+, as before, and Cmd+, on macOS. A program that bound another one by itself, and moves to this, keeps both
  for the people who use it: `standardKeys = mapOf(Command.PREFERENCES.id to listOf(KeyChord(KeyCodes.COMMA, control = true),
  KeyChord(KeyCodes.S, control = true, alt = true)))`. The menu shows the first. `control` is Cmd on macOS.
- `ConsolePanel` looks as the design draws it (EDITOR-154). Nothing to do. A test that reads its texts finds the count as "× 3" and
  the filter's placeholder as "Filter", and rows are 36 high.
- A menu's chosen row keeps its icon, and its check stands at the right, before its keys (EDITOR-ALIGN-23). `MenuItem.detail`, as a
  count, stands straight after the name. The same in a `Dropdown`'s list and in quick menus. A picture test of a menu shows it.
- Preferences (EDITOR-ALIGN-22): pages under a page show in the list only while that page or one of them is open. Opening one from
  elsewhere, as by its name, and the search show them.
- The middle mouse button scrolls Preferences' columns, the start page, menus, quick search and every list (EDITOR-ALIGN-24).
- The console's chosen message closes at a press anywhere else in the window or by Escape (EDITOR-ALIGN-20). It stayed open until it was
  pressed again.
- The window's own buttons are 46 wide, as the design has them, where the person did not choose. Preferences, Wide window buttons, turned
  off has them 34 as before.

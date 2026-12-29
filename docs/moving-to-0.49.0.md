# Host 0.49.0

**A program with a 3D view (`SharedView`) on Windows waits with this version**: a view there can still stay black, flicker or lose the
graphics device, as with 0.46.0 to 0.48.0 (EDITOR-192). It is not mended here. A program without one takes it.

It brings compose-lib 1.0.16 and compose-kmp 1.13.0-24.

## Shared parts seen at once, nothing to change (compose-lib 1.0.16)

- Setting rows (`SwitchRow`, `CheckRow`), sections and panel headings have no filled ground under the pointer (EDITOR-ALIGN-41).
- The start page shows that it scrolls, by the fade with an arrow.
- A panel's free side edge is taken hold of from 6 px beside it too, over its whole height, folded or not.
- Tab hides the floating panels and shows them again while the view has the keyboard. Named panels and settings' names have their menus on a
  right press (EDITOR-ALIGN-36).
- The line round a choice in one track is whole as a panel's first row.

## Home in the title bar

- Its tooltip shows New's keys only where New opens the start page: none with `newMakesDocument`, or where the program runs New itself
  (`ownCommands`).
- It is called "Start", as the design says, where it was "Start: a new document, or one to open". A test that finds it by its name, and a
  program with languages of its own, needs the new word, with the context "where a program starts".

## Start page, rulers, pairs of numbers and the status line (EDITOR-185, compose-lib 1.0.16)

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

## The open document in feedback (EDITOR-191)

- The feedback card (F12) offers "Attach the document", never ticked by itself. Ticked, the document in front goes along as it stands when
  it is sent, unsaved work included; nothing is saved and no file changes. A program on the frame has it with no change.
- A program that sets `BugFiling.source` itself passes `document = state::feedbackDocument` to `BugSource`. Without it the card offers
  nothing.
- The document has to give its content: `DocumentModel.snapshot()` or `crashCopy()`. One with neither is offered only while it has nothing
  unsaved, as its file.
- `HostDocuments.contentOf(document)` gives the same content to any other use; `hasContent` says whether there is any.

## Shared parts (EDITOR-189, 190 and 195, compose-lib 1.0.16)

Faults mended, nothing to change:

- A switch or a switch row with mixed values says so to screen readers.
- A kept sum in a `NumberField` can be dragged and stepped, by its last number. A press on a mixed or empty number starts typing.
- `FilePicker`: a name typed with another of its types' endings is saved as that type, with no second ending.

New, each off unless a program asks:

- `NumberField`: a yellow line for a value past its soft range. `FieldButton(enabled)`.
- `ColourPicker(onStart, onEnd)`: a drag's start and end, so it can be one undo step.
- `ColourSwatch`: a `LightColour` as its swatch alone, for a row of a node's card, with the same picker (EDITOR-195).
- `OneOffPanel(takesKeys = false)` leaves the keyboard where it is.
- `HeadsUp(icon, note)`, `Hung(icon, size)`.
- `Prompt` with an `AnnotatedString` under the question, its links underlined; `Answer(escapes = true)` is what Escape gives, else the first.
- `TreeItem.onEdit` draws a pencil, `TreeItem.note` a quiet second line.
- `Action(tip)` and `NoticeAction(tip, enabled)`.
- `FilePicker` has a right-click menu, and a mouse's back and forward buttons work in it.
- Words to translate: `DittoWords.edit(what)`.

## Enter leaves a value's field (EDITOR-ALIGN-35, compose-lib 1.0.16)

- Enter in `Field`, `NumberField`, `AxisField`, `PairField`, `PathField`, the hex of a `ColourField` and the toolkit's `TextInput` keeps the
  value and gives up the keyboard, as `toolkit.ui.NumberField` did already, so a drag right after changes the number. A refused value stays
  in red. With nothing typed the field is left too, and Enter goes on to the dialog or the editor as before.
- A program whose `onEnter` returns true took Enter itself: the field then stays unless the program clears the focus. One that returned true
  only to keep Enter from its surroundings now clears the focus there too.
- Enter on a kept sum with nothing typed leaves the sum as it is, where it turned it into its result. A plain number typed replaces it.
- After Enter or Escape in a field of a `OneOffPanel`, the panel has the keyboard: the next Enter applies it, Escape cancels.

## Unsaved work is offered back whatever the next run's process id

A killed run's work was neither offered nor safe where the next run got its process id, as happens in Wine: the new run took it for its
own, wrote over it and deleted it as it quit (EDITOR-188). A run's name, which names its directory under `recovery` and ends its log
file's name, now has a random part after the process id, `4312-9f1c…`. Work kept by older hosts is still offered. A program changes nothing,
unless it reads the process id out of those names.

## Enter reaches the view after a tool was clicked

A tool clicked in an `ActionBar`, `ToolStrip` or `ToolButton` kept the keyboard, and its button took Enter as a press of its own, so a
document's `keyActions` bound to Enter weren't heard (EDITOR-193, with compose-lib 1.0.16). The keyboard now stays with the
view; Tab still stops at the tools. A program changes nothing. Compare `Key.code` with `KeyCodes`, never Compose's `keyCode`: in a page
that is the browser's own number.

## What is typed is kept as its tab closes (EDITOR-199)

- Ctrl+W, a middle click on a tab, the cross and Quit first keep the value still being typed in a field, as a click elsewhere does. It was
  lost, and a tab with no other change closed without asking. A program changes nothing.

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

## Links in About (EDITOR-197, compose-lib 1.0.16)

- `ProgramAbout(links = listOf("Third-party licences" to { … }))`: lines under the version and the facts, each a link. A press closes About
  and then runs the link's action. The words are the program's to translate. "Copy" leaves them out.

## New documents, Save as and unsaved work of an editor in another runtime (EDITOR-163)

A program whose documents are another runtime's (`DocumentService`, `JvmDocumentService`, `EmbeddedDocument`) only opened files that were
there. Its file type can now give all that `FileDocumentType` asks for:

- `EmbeddedDocument.new({ service }, type, FilePath.of("Untitled.txt"), directory, scope, failed)` for `new`: the tab shows at once, and
  Save asks where. The other runtime makes the document in `JvmDocumentService.make(type, directory)`.
- `EmbeddedDocument.recover(service, type, copy, file, directory, scope, failed)` for `recover`: `JvmDocumentService.readKept` reads the copy.
- Save as, and the copies kept against a crash, need nothing from the program: the document's own `snapshot`, `saveAndWait(file)` and
  `crashCopy` are used where it is. Its work is kept as the system ends the program and after a failure too.
- `EmbeddedDocument.file` and `untitled` follow the document.
- The service's version is 2: both runtimes take the same host. One of its own implements `new`, `recover`, `saveTo` and `copy` where it
  has them; `DocumentState` has `file`, `untitled`, `copied` and `number` at its end, all with defaults.
- `DocumentSnapshot.filesOf(files, file)` gives what a snapshot would write as `file`, with nothing written.

## Keys of a view that hears its own (EDITOR-162)

- `LocalEmbeddedKeyHandler` is public, on every platform. A document whose view is drawn elsewhere (a module of its own, another runtime)
  reads it in its content and gives it the keys the view leaves: `keys.pressed(chord, preview = false)`. The program takes the key as if
  it were pressed in the window, and the answer is whether it did anything with it. An `EmbeddedDocument` made only to pass keys on can go.

## Embedded editors in a browser (EDITOR-161)

- `EmbeddedEditor`, `EditorSurface` and `EditorBounds` are common code, so a page has them too: an embedded editor stands in its tab, and
  is hidden while a menu, a dialog or a popup is over it. `EditorBounds.parent` is 1 there, the page.
- For a view that is an element of the page: `ElementSurface(element)`, kept by the document, shown by `EmbeddedElement(surface, modifier)`
  in its content, `surface.focus()` in `takeKeyboard` and `surface.close()` in `close`. The element goes in the page as it first shows. A key it
  doesn't take, its event's default not prevented, is the program's.

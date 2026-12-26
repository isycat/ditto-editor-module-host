# Host 0.46.0

## Fixed

- A native program that sets `EditorProgram.icon` starts again (EDITOR-126). It ended at once with "No Compose UI graphics
  implementation is registered". One that gives `runEditor` an `icon` of its own to get round it may leave that out.
  `appIconPainter` can be called anywhere in `main`, before any window.
- Web pages: letters typed fast into a text field keep their order where frames are slow (EDITOR-114). Seen in quick search
  in Firefox and WebKit, it could happen in every field made with Compose, in any browser.
- Web pages: typing over a selected value, as a colour's, no longer stops the whole editor (EDITOR-128; `setBaseAndExtent`
  and "offset is larger than the node's length" in the browser's console).
- Web pages: files dropped together with one that opens are all kept, beside it and under their own names, so a deck shows the
  pictures dropped with it (EDITOR-139). They were thrown away. Where a name is taken already, the drop gets a directory of its
  own, named after the file that opens. One the browser can't read, as a directory, is said, and the rest opens.
- The two about typing hold for every text field within `EditorTheme`, a program's own and those in popups too, however the page starts
  Compose. Nothing to do.
- However Preferences close (their tab's close button, `closePreferences()`, `preferencesOpen = false`), what they covered is in
  front again, not the tab beside them (EDITOR-130). Only Escape did so. Nothing to do.

- Windows: the interface closes the handles of the pictures a `SharedView` shows once OpenGL has imported them (EDITOR-131). The
  driver does not, so each picture left three open for as long as the program ran. What a `SharedPictures.Picture.takeHandles()`
  gives is the interface's to close: a producer that closes those handles itself, to get round this, must stop.

## New

- `DocumentContext.chooseDirectory()` asks which directory to work in, as the menu's "Open a directory…" does: for a
  button in a panel or document that has none (EDITOR-116).
- `EditorPanel.showsAlone(place)`: a panel says by where it works whether it shows with no document in front. A tree of files
  returns `place.documents.workspace != null`, so it is not there beside the start page and is there once a directory is
  open. Without it `showsAlone` holds, as before.
- `toolkit.ui.FileIcons.of`: the icon and colour quick search shows a file by, the same as in the program's tree of files. The
  program, or the module that knows its files, sets it once as it starts: `FileIcons.of = { file -> FileIcon(icon, color) }`.
  Null is the plain file's icon, and an icon without a colour has quick search's own. A program with a quick search of its
  own finds the file in `SearchResult.file`.
- `EditorProgram.without`: commands of the host's that nothing in the program does, such as `setOf(Command.FRAME)` for one
  with no view to fit a selection in. They have no keys and are not on the Keyboard page.
- `ProgramAbout.facts`: further rows in the About window under the version, such as `facts = { listOf("Graphics" to card, "Java" to
  version) }` (EDITOR-134). They are read as it opens, and its copy button copies them too.
- A docked panel says what its heading holds (EDITOR-136, 137), all of it read as state and none of it changing the panel's
  `title` in the View menu and on the Keyboard page:
  - `EditorPanel.namedThing(place)`: the one thing it shows, as an inspector the thing chosen. The heading has that thing's icon
    and name instead of the title. The name is shown as it is, never translated. `about` is a line more, the heading's tip.
  - `EditorPanel.headingActions(place)`: buttons at the end of the heading while the panel is in front, such as a lock (`on`) or a
    plus that opens a `menu`. Take them out of the panel's own first row. A program opens such a menu itself with
    `Docks.openMenu(panel, "Create", listOf("Light"))`, the last being the submenus that show, and closes it by `menuOpen = null` (EDITOR-144).
  - `EditorPanel.heldThings(place)`: further things the panel holds, each a tab after its own that closes by its cross, a middle
    click or a right click. The panel keeps the list and draws the chosen one as its content.

  A panel that says any of these has its heading even where it is alone in its dock, so it draws no `PanelHeader` itself.
  Programs with `Docks` of their own override the same three there.
- `NumberField(word = "Wall")` (`toolkit.ui`) has a small word before its number, for a field with no label beside it, and
  `Section(icon = …)` an icon before its title (EDITOR-141).
- `Modifier.clearOfNotice()` (`toolkit.ui`): marks what the person works in at the top of a document, such as its find panel.
  Where a notice that stays would cover any of it, in a window of any width, the window's content stands below the notice
  for as long as both show (EDITOR-117). It goes on the panel itself, not on the place it stands in.
- `runWindow(openGlAfter = job)`: on Windows, the window's first OpenGL frame waits until that work of the program's has ended
  (done, failed or cancelled; 10 seconds at most). The CPU draws its frames until then, so it opens as early as before. For
  a program that must reach the graphics driver through another graphics API before the window's own drawing does
  (EDITOR-127). Without it nothing changes.
- `EditorDocument.dropPatterns` and `EditorDocument.dropped(files)`: a document takes files dropped on its window from the
  computer, as pictures (EDITOR-139). `dropPatterns = listOf("*.png")` says which, by name, and `dropped` is given those and
  returns whether it took them; false leaves them to the program, which opens them as before. A document that says nothing is
  never asked. Nor is one where a file dropped with them is no file of its patterns and opens in the program, as a deck with
  its pictures: the deck opens. A program with a window of its own calls `HostDocuments.dropped(files, document)` where it
  called `openDropped(files)`. On a page the files given are copies in the program's own files. Native macOS windows take no
  dropped files yet.
- Web pages: "Download a copy" in the menu, after "Save as…", and in quick search hands the document in front to the browser as
  a download, for every program with the ditto frame (EDITOR-135). It holds what Save would write, unsaved work included, and
  the document stays as unsaved as it was. Nothing to do where a document has a `snapshot()`; one without gives its own
  file, once saved. Where a snapshot writes several files each is a download, and the browser may ask the person to allow that.
  - A program with a frame of its own calls `HostDocuments.download(document)` where `HostPlatform.downloads` is true.
  - A platform of the program's own over `BrowserHost` has both already. One that hands files over in another way overrides
    `HostPlatform.download(name, bytes)`.
- **Web pages show in the browser version.** `toolkit.web.WebView` works in a browser page and `webViews` is true there, so
  code that hid a preview where it was false now shows it. `runBrowserEditor` and `BrowserEditor` need nothing more; a page
  that composes the view in a frame of its own gives it the program's files with `LocalPageFiles`.
  - What the page names (pictures, styles, scripts, fonts) is read from the program's files, within the directory worked in.
  - `onLink` hears what it hears on the desktop: a link to a file beside the page is a `file:///` address of the program's files.
  - Serve the program without a content security policy, or with one that allows `'unsafe-inline'` and `data:`: the page is held to it too.
  - What it doesn't do is in `docs/webview.md`, "In a browser page".

## Changed

- The headings of docked panels are as the design draws them (EDITOR-136): 34 high, names without icons, the one in front lit
  with a line under it. Hovering one no longer shows a button that moves the panel into its own window: Float in its menu does,
  and dragging it out.
- `EditorPanel.showsNamed` has no effect and is deprecated, as is `Docks.showsNamed`: a heading's menu always has Fold, Dock left
  or right, and Float after the panel's own entries. Remove it, and say which thing the panel shows with `namedThing`.
- In a window under 900 dp wide, what is below the title bar stands below a notice for as long as the notice stays. It
  covered the document's first lines, its view switch and its find field there. A notice that goes by itself moves nothing,
  nor does one a program places itself with `noticeTop`. The start page (`HostStart`) does so in a window of any width; a
  program that draws its own marks it with `Modifier.clearOfNotice()` (EDITOR-148).
- `EditorPanel.keyActions(place)` is heard, as its documentation always said and the host never did: while the panel shows,
  before the program's commands, wherever the keyboard is (EDITOR-122). A module that already gives some has them act now;
  look at any on a plain key. They are on the Keyboard page too.
- On macOS a program with the ditto frame writes keys as the Mac does: "⇧⌘S" for "Cmd+Shift+S", the modifiers in the order
  ⌃ ⌥ ⇧ ⌘ (EDITOR-123). `KeyChord.text`, `Keymap.text` and `label` give that, so a program must not split what they give at
  "+": `toolkit.ui.keyCaps` does it. Files keep "Ctrl+Shift+S". A program without the frame keeps the names unless it sets
  `toolkit.appshell.keys.MacKeySigns.shown`.
- On macOS a native program's window has one title bar, the program's own, with the system's three buttons at its left and
  the program's mark after them (EDITOR-124). `runEditor` does this by itself. `runWindow(ownCaption = true)`, which macOS
  passed over before, now gives `controls` there as on Windows: lay a `TitleBar` with them, or pass `ownCaption = false` and
  keep the system's bar. A bar of the program's own making leaves `WindowControls.systemButtons` free at its left.
- The Keyboard shortcuts window is as the design draws it: keys in caps, a search, and two columns, 940 wide (EDITOR-132). In a
  module's `ShortcutLine.Gesture` the names of keys, "Click", "Drag", "Wheel" and "Right click" get caps, written "Ctrl+click",
  "Q W E R" or "Drag from empty space"; other words stand as they are.
- `AddMenu` in a panel's heading (`PanelHeader`) is as large as the heading's other buttons, 28, so its plus stands in line with
  theirs; it was the 20 of a section's heading, which it keeps there. It has the small corner triangle of a button that opens a
  menu (EDITOR-133).
- From compose-lib 1.0.9, seen without a change in the program: a dialog over a white page has its shade, `Rulers`' left ruler stands
  beside the page with upright numbers, and `Slider(small = true)` has a bar for a handle and is 28 high.
- `InspectorHeading` looks as a section's heading does: 12, semi-bold, in the text's own colour instead of grey (EDITOR-141).
- `Icons.Game` is the design's controller (EDITOR-138).
- `Icons.Environment` is the design's mountains under a sun (EDITOR-146).
- Quick search, just opened, no longer begins with commands that only move the caret: an action whose own keys are the
  arrows, Home, End or the page keys comes last until it is typed. Nothing needs to be marked.
- compose-lib 1.0.9. In quick search and the commands' list a mouse at rest where they open chooses nothing (EDITOR-121),
  Preferences' list has its bar, and its search order is the design's (EDITOR-119).
- "Feedback saved in ..." and what else F12 says after its card stands below a notice of the window's that is in its place, no longer over it (EDITOR-115).
- Programs on Linux: a modifier key held alone (`KeyHold`) is cancelled as the window manager takes the keyboard or a click for itself while the window stays the one in use, as for Alt+Tab with one window, or a window clicked or dragged with Alt.

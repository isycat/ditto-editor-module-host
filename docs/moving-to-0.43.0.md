# Host 0.43.0: the ditto design

**Web pages: take [0.43.1](moving-to-0.43.1.md) instead.** On 0.43.0 a page can stop as its title bar is drawn again.

Every program on the host takes the ditto design's look at once. The parts are compose-lib's `com.isycat.compose.ditto`, which the host brings with it.

## Do this when you raise the version

- **Fonts.** Lay `ditto-fonts/` (in compose-lib-ditto's jar) beside a native program, as you do `fonts/toolkit-symbols.ttf`. A page gets it from toolkit-widgets' `page` jar. The Selawik page fonts are gone.
- **Colours and type.** Drop your own `LocalColors` and `LocalType` once you are ready; without them you have the design's.
- **Your panels.** A panel's `commands` now also show in its heading's menu. Override `headingMenu` for others, and `showsNamed` where the panel shows one named thing.
- **`EditorProgram.about`** gives you About in the menu, and names you on the start page.
- **`EditorProgram.start`** may be left out: `HostStart` then shows. Call it yourself to pass recent documents with pictures, presets and cards.
- **`EditorProgram.actionBar`**: a piece of your bar with and without the extra buttons. The program then asks once "How many buttons do you want?". Read the answer from `state.settings.actionBar` and add your hide, isolate and delete buttons for `BarFill.Clicky`.
- **`EditorProgram.overText`**: true where your documents are text, so quick search shades them.
- **Translations.** There are new English texts to translate.

## New

- `InterfaceLook` (tabs filled or underlined, dialogs blurred or not), `InterfaceSettings.tabLook`, `actionBar`, `asksActionBar`, `blurDialogs`, `choiceSetting`
- `PreferencesPage.of`, `interfaceSection`, `filesSection`, `keyboardPreferences`: pages as sections of settings, which settings search finds
- `OverWindow` (a dialog over the window that has every key), `Notice`, `HostDocuments.notice`, `HostDocuments.warn()`, `JobNotice`
- `LocalPanelMenu`, `Docks.fold`, `folds`, `headingEntries`, `showsNamed`
- `BugFile`, `LocalFilesToAttach`; `dittoWords`

## Also in it, apart from the design

There is no 0.42.0: its fixes are here.

- **Unsaved work is kept when an error in the interface ends the program**, in Java and natively (EDITOR-85, 86). A program that calls `runApplication` itself passes `onFailure` for it; a native program with a window of its own sets `OwnWindow.onFailure`.
- **A window that can't lay out or draw no longer stays frozen** (EDITOR-86, 87). The program ends with a report: natively at an error while a frame is drawn, in Java where a layout fails, or a drawing goes on failing for 2 seconds.
- A layout that first fails as the window handles an event gives `onFailure` the real error (EDITOR-90).
- A document can ask for quick search, natively too (EDITOR-88).
- The log folds a repeated message by level and text, and keeps up to 5 different stacks of it (EDITOR-89).
- Undo is grey in the menu where there is nothing to undo (EDITOR-84).

## Changed

| Name | Now |
|---|---|
| `Dropdown` | no `outlined` |
| `SearchField` | no `large` |
| `TextInput` | no `fill`, `width` or `hover` |
| `DiceButton` | no sizes |
| Number fields | fill their row (give them a `weight` where several share one) and work out sums |
| `IconButton` | no `iconSize`; `size` takes the nearest of the design's |
| `HoverTip` | no `offset` |
| `PopupMenu` | no `focusable` or `beside`; menu letters are no longer underlined |
| `MenuItem` | no `prefab`; `deletes` is new; `heading(label)` has no icon |
| `LabelColumn` | `(standard, width, range, onWidth)` |
| `Section`, `FieldRow` | no `icon`; no `labelColor` |
| `DocumentModeBar` | only the tools; the choice of mode floats in `DocumentModeContent`. Where you place your own, pass `choice = {}` |
| `AppShell` | no `startTip` |
| `HostScreen`, `EditorWindow` | no `searching`; no `searchScale` |
| `QuickSearchLayer` | no `scale`; `shades` is new |
| `rememberTabStrip` | new parameters |
| `HostWindows` and others' `banner` | `fileTypes: FileTypesOffer?` |
| `FileTypesBar` | takes a `modifier`; the `onChanged` lambda is last |
| `SavePrompt` | takes the documents, or `OpenDocuments`; it and the crash notice are layers of the window |
| `interfaceFamily` | read only; use `useDittoFonts` |
| Preferences | a tab (`PreferencesDocument`), no longer a window: use `HostDocuments.worksOn` for the document being worked on, and `openPreferences(page)` |
| `UNDO_STEPS_TAG`, `REDO_STEPS_TAG` | in `toolkit.ui` |

## Gone

| Name | Use instead |
|---|---|
| `LabelledIconButton` | `Button` with an icon |
| `BackToDefault`, `ROW_END`, `LocalRowEnds` | `FieldRow`'s `reset` |
| `WindowTabBar`, `TabBar`, `StartTab`, `BarTab`, `WindowTab`, `TabFace`, `WindowButtons`, `UndoRedoButtons`, `SearchPill`, `LocalWindowBarOwnOnly`, `tabStripArea` | the design's `TitleBar` and `Tabs` |
| `TAB_BAR_HEIGHT` | `titleBarHeight` |
| `QuickSearchPanel`, `QuickSearchState`, `quickSearchKeys`, `quickSearchPlace`, `matchPositions` | the design's `QuickSearch` |
| `HostBarActions`, `HostMenu`, `UndoButtons`, `TabWithMenu`, `DocumentTab`, `documentMenu` | nothing: the host's bar has them |
| `preferencesAsked`, `PreferencesPage`'s public `content` | `openPreferences`, `PreferencesPage.of` |
| `toolkit.ui.FileBrowser`, `FileEntry`, `FileSort`, `NaturalOrder`, `PickerKeys` | the design's `FileBrowser` |
| `ProblemBar`, `LeftUnsavedBar`, `SavePromptBody` | the window's one notice; `SavePrompt` |
| `NUMBER_LEAST`, `NUMBER_MOST`, `PREVIEW_DELAY_MS`, `Metrics.inputMaxWidth` | nothing |

`GraphCard`, `GraphGrid` and the rest of `toolkit.ui.graph` still work, but are deprecated: use the design's `NodeGraph`.

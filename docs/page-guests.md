# A program in another program's page (PageGuest)

A web program on this host can open the documents of another one, a program of its own, without having it in its download:
the **window** program loads the **guest** program when the first file of its is opened, made or recovered, and the guest's
documents are tabs of the window like any other. On the desktop a program has the other's module built in; this is the same
for a page, where that would double what everybody downloads.

There is one title bar, one strip of tabs, one menu, one search, one Preferences, one set of keys and one place for files: all
the window's. The guest has its documents, what they hold, their undo and what it shows. Neither is changed for it: a guest is
the program's own page build, started in another page.

## The window's side

```kotlin
val circuits = PageGuest("./circuits/circuits.mjs")          // beside the page, or a full address
val circuitType = circuits.fileType(
    id = "circuits.design",                                  // the guest's own type's id
    name = "circuits", icon = Icons.File, extensions = listOf("circuit"),
    saveTypes = listOf(/* as the guest's own type has them */),
)
```

Make it once, in `main`. Register `circuitType` in a module of the program's own, as any file type
(`host.files(circuitType)`): Open, New, recents, files dropped, Save as and work kept from a crash then know it, all before the
guest is loaded. What needs the guest waits for it:

| `PageGuest` | |
|---|---|
| `loaded` | whether it is there, read as state |
| `holds(document)` | whether a document of the window's is the guest's |
| `menu(rows)` | the guest's whole menu for its document in front, for `EditorProgram.menuOrder`: the window's own rows in it are those of `rows`, under the names and icons the guest gives them |
| `searchables()` | what its `EditorProgram.searchables` finds now, for the window's |
| `pages()` | its Preferences pages, for `EditorProgram.pages` |
| `noticeTop` | how far down a notice stands over its document, for `EditorProgram.noticeTop` |

All are empty until it is loaded, and are asked anew each time the window shows them. The actions of the document in front
(`commands()`, `keyActions`) are the tab's, so the window's search, menu and keys have them with nothing to do.

```kotlin
menuOrder = { state, rows -> if (circuits.holds(state.front)) circuits.menu(rows) else ownMenu(state, rows) },
searchables = { state -> ownFinds(state) + circuits.searchables() },
pages = { state -> ownPages(state) + circuits.pages() },
```

- **Loading.** Files opened at the same time share one load. One that fails (no connection) opens nothing, says why as any file
  does, and the next file loads it again. A new document's tab shows at once, empty until the program is there.
- **Preferences.** `pages()` are the guest's own, and what every program has (the interface, keys) is the window's: leave out a
  page of the guest's that says the same again, and put the rest under one page named for the guest.

## The guest's side

The program's `main` stays as it is: `runBrowserEditor` sees that a page offers it a place, and starts there without a title
bar. In it, `session.documents` is a `GuestDocuments`: `show`, `open`, `save`, `close`, `openPreferences` and the rest do what
they say, in the window.

- **A canvas of its own** (WebGPU, WebGL) goes in `behindInterface()`, never in `document.body`: with `position: absolute` and a
  negative `z-index`, placed by `positionInWindow()` and `windowDensity()`. In the program's own page that is the page's body, so
  one code serves both.
- **What it loads beside itself** (a worker, a font, a second module) it names from `programAddress`, not from the page:
  `new Worker(new URL('./solver.mjs', programAddress))`.
- **A document's file** is the window's: same origin, same paths (`context.files`), so nothing is copied between the two.
- **`snapshot()`** is taken in the guest and written there too, where the file's store is the page's own. A document that
  `savesByItself` is asked to.
- **Not used in a guest:** `makeDocuments`, a title bar icon, About, `start`, and anything a program adds to its title bar.

## Packing both

The guest's page build goes in a directory of its own beside the window's: its modules, without `index.html`. Skiko, the part
that draws, is the largest file they share; with the **same host version** in both, the guest's `skiko.mjs` can be one line and
the browser keeps one copy:

```js
export * from '../skiko.mjs';
```

Leave out the guest's `skiko.wasm` then. Fonts (`ditto-fonts/`, `fonts/`) are read beside the **page**, so the window's serve both.
`.github/scripts/page-guest.mjs` packs and checks such a page, of Notes and Cards (`editor-module-browser-app`).

The address must be one the page may import: the same origin, or one that allows it. A page with a content security policy
needs `script-src` for it and `'wasm-unsafe-eval'`. A guest made with a host whose messages have another form is not started,
and the file says so; that form changes rarely, and `moving-to-*.md` says when.

## Measured

Cloud container, Chromium, two copies of Notes in one page: 220 MB with one, 248 MB with both sharing Skiko, 282 MB with a Skiko
each. Loading the second, its download aside, takes 0.14 s.

## What it does not do

- **One thread.** A page has one, and both programs run on it: while a guest opens or packs a large document, the whole window
  waits, tabs of the window's own too. Long work belongs in a worker, in the guest as in a page of its own.
- **One view.** The guest shows one document at a time. With the window split and a guest's document on both sides, the side not
  in use shows its title until it is pressed.
- **Its dialogs and notices cover its own area,** not the title bar. Those of the window cover everything.
- **What lies over it is not blurred:** a see-through panel or menu of the window's shows the guest sharp beneath.
- **Settings pages** of the guest are found in the settings' search by their title alone, and the keys of its modules are on the
  window's keys page while a document of the guest's is in front.
- A document's `keyLeft`, `carryTarget`, `backForward`, `anotherView` and a `KeyAction`'s `hold` do not reach the window.

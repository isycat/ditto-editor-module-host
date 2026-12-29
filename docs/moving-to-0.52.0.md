# Host 0.52.0

It brings compose-lib 1.0.23.

`DocumentService` is version 2 now: a native program and its JVM part take this host together (see EDITOR-163 below).

## The licences of what a program holds (EDITOR-224)

- `ProgramAbout(licences = { listOf(Licence(name, text), …) })`: About then has the link "Third-party licences" by itself, under the
  program's own `links`, to a dialog with the names at the left and the chosen one's text at the right. The texts are asked for each time
  it is pressed, and may be read from files there. A read that fails is told in the window.
- A program takes out its own dialog, and its own link to it in `links`.
- Without the host's About: `Licences(licences, onClose)` of compose-lib.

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

## Undoing in a field (compose-lib 1.0.23)

- A field's undo begins anew with each value set from outside, so Ctrl+Z never brings back the text of what the panel showed before. A program
  that wrapped its panel in `key(chosen)` for that takes it out.

# Host 0.48.0

## Chips on a page

A page's filter chips are Material 3's (EDITOR-ALIGN-26): 32 high, 12 px corners, round while on, with the check in the icon's
place. `Chip` takes that size at the standard size, so a page puts its chips in `DittoSized(DittoSizes.Standard) { … }`, 8 px apart.
Beside a 40 high field they are centred on it. Chips a program has in a dialog, outside its rows of settings, were 40 high and
are 32 now. In compact views and in narrow windows they are as before.

## Texts say "type", never "kind"

- A file no module reads says "notes.docx could not be opened: it is not a type of file this program reads." It named the program's
  endings, or said that no kind of file took it (EDITOR-ALIGN-26).
- "{file} does not open: {why}" is "{file} could not be opened: {why}" now. A program with languages of its own translates it again,
  and "it is not a type of file this program reads", with a full stop and without. A test that reads the message finds the new words.
- A program's own texts are its own to change: `NamedThing.kind`, names of its file types, labels of its settings.

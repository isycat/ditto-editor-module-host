# Views of a document (HOST-DOCUMENT-VIEWS)

The owner, 12-14: every program on the host shows a document's ways alike, "an html viewer should be able to do a
source/split/preview editor etc.", and a module may be views alone ("an image viewer should be able to just render an
image"). dittoCODE's design: docs/language-modules.md there (IDE-137).

- A module's view of a document is a `DocumentView` (com.isycat.editormodule.ui): its name, icon and tip on the choice,
  whether the document is edited in it (a live view, a table) or only shown (a preview), its content and its tools.
- A document with views keeps a `DocumentModes`: Source, its views, and Split (the source beside its first view that
  only shows) where it has one. `DocumentModeBar` is the one choice every program draws, by default in this order:
  Source, the views that edit, Split, the views that only show (a module may give its own order and Source tip, as a
  table first); then the shown view's tools and the document's own.
  `DocumentModeContent` lays out what is chosen; Split's edge is the host's `Splitter`, double-click puts it back at half.
- A views-only document (an image) draws its view as its content, with no bar.
- Next, in this row: views drawn by a module's own process into a shared GPU picture, with full-rate frames and raw
  input (dittoCODE's IDE-137 lists the bar), and the system's web view on it (HOST-WEBVIEW, design in webview.md).

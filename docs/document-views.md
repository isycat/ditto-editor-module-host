# Views of a document

Every program on the host shows a document's views uniformly: a document can support source, split, and preview modes,
and a module may be views-only (for example, an image viewer).

- A module's view of a document is a `DocumentView` (com.isycat.editormodule.ui): its name, icon and tip on the choice,
  whether the document is edited in it (a live view, a table) or only shown (a preview), its content and its tools.
- A document with views keeps a `DocumentModes`: Source, its views, and Split (the source beside its first view that
  only shows) where it has one. `DocumentModeBar` is the one choice every program draws, by default in this order:
  Source, the views that edit, Split, the views that only show (a module may give its own order and Source tip, as a
  table first); then the shown view's tools and the document's own.
  `DocumentModeContent` lays out what is chosen; Split's edge is the host's `Splitter`, double-click puts it back at half.
- A views-only document (an image) draws its view as its content, with no bar.
- A view of a web page is the system's own web engine, in a process of its own (webview.md).
- Future work: views drawn by a module's own process into a shared GPU picture, with full-rate frames and raw
  input.

# Host 0.46.0

## Fixed

- Web pages: letters typed fast into a text field keep their order where frames are slow (EDITOR-114). Seen in quick search
  in Firefox and WebKit, it could happen in every field made with Compose, in any browser. `runBrowserEditor`,
  `BrowserEditor` and `showWebApp` need nothing more, and a program's own fields inside them are right too. A page that
  starts Compose itself puts its content in `TypedInOrder { … }`.

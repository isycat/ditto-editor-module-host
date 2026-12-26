# Host 0.46.0

## Fixed

- Web pages: letters typed fast into a text field keep their order where frames are slow (EDITOR-114). Seen in quick search
  in Firefox and WebKit, it could happen in every field made with Compose, in any browser. `runBrowserEditor`,
  `BrowserEditor` and `showWebApp` need nothing more, and a program's own fields inside them are right too. A page that
  starts Compose itself puts its content in `TypedInOrder { … }`.

## New

- **Web pages show in the browser version.** `toolkit.web.WebView` works in a browser page and `webViews` is true there, so
  code that hid a preview where it was false now shows it. `runBrowserEditor` and `BrowserEditor` need nothing more; a page
  that composes the view in a frame of its own gives it the program's files with `LocalPageFiles`.
  - What the page names (pictures, styles, scripts, fonts) is read from the program's files, within the directory worked in.
  - `onLink` hears what it hears on the desktop: a link to a file beside the page is a `file:///` address of the program's files.
  - Serve the program without a content security policy, or with one that allows `'unsafe-inline'` and `data:`: the page is held to it too.
  - What it doesn't do is in `docs/webview.md`, "In a browser page".

## Changed

- "Feedback saved in ..." and what else F12 says after its card stands below a notice of the window's that is in its place, no longer over it (EDITOR-115).

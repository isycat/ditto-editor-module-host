# Host 0.46.0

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
- Programs on Linux: a modifier key held alone (`KeyHold`) is cancelled as the window manager takes the keyboard or a click for itself while the window stays the one in use, as for Alt+Tab with one window, or a window clicked or dragged with Alt.

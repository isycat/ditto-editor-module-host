# The system's web view

A web page as a view of the interface, drawn by the system's own engine (WebView2 on Windows, WKWebView on macOS,
WebKitGTK on Linux) in a process of its own, for every program on the host (dittoCODE's HTML preview). No program ships
a browser. Compose has no web view; the libraries that add one on the desktop bring Chromium and run on the JVM only.

`toolkit.web.WebView(file, text, modifier, onLink)` (toolkit-webview) draws `text` as the page `file` holds, on the JVM
and in a native program. A new text shows as it is given, scrolled where the page was.

## The bar, and where it stands

- The page shows as the person's browser shows it: CSS, pictures, scripts, fonts, at the window's scale.
- It is one of the interface's views: everything drawn over it (menus, completion, tips, a dragged tab) shows over it.
- Frames as the interface shows them while the page animates; none while it is still.
- Pointer, wheel, keys, focus and the pointer's shape pass both ways. *Open:* text composed by an input method (IME).
- The engine crashing or killed leaves the program running; the view says so and starts it again.
- The page reaches nothing the person didn't open: a link goes to `onLink`, no window, menu, dialog, download or
  permission of the engine's own opens, and nothing a page stores is kept. The page's own files load from beside it.
- On the web (wasm) there is no other process: `webViews` is false there. *Open:* the page as an iframe.

## Two ways to show it, and the choice

1. **A child window over the view.** Each system's usual embedding, but drawn above the whole window: the interface's
   popups are layers inside that window, so the page would hide them.
2. **Pictures the engine draws, shown by the interface**, with the person's input passed to it.

The choice: 2. A picture is an ordinary image of the view, so it scrolls, clips and is drawn over as any other.

## toolkit-web

The engine and its controller run in `toolkit-web` (toolkit-webview-native, C), a small program for each system, so a hung
or crashing one never takes the program with it. `web.h` names the messages, which pass on its standard input and output:
the view's size and scale, the page's address and text, input; back come pictures, the pointer's shape, links, and choices
(`<select>`), which the view opens in the interface's own menu as an engine's would be a window. It ends as its input does.

Pictures cross as pixels, not as shared GPU memory: only the rows that changed since the last, one at a time, the next
sent once the last was drawn. That works alike on every graphics card, on the JVM and natively, with nothing to leave
behind. Measured on Linux (4 cores, software drawing, 12-22): first picture 0.4 to 0.7 s after the program starts, a
retyped text shown in 26 to 31 ms, a full HD page animating in every row at 34 pictures a second. Shared GPU memory
(`toolkit.ui.host.SharedView`) is the next step if a page must animate faster than that.

`page.js` runs beside each page: it tells the pointer's shape and choices, and keeps where the page is scrolled to. A new
text's pictures are held until it stands and is scrolled back, so typing neither flashes nor jumps.

- **Linux.** The system's `libwebkit2gtk-4.1` (or 4.0), loaded as the program runs, in a `GtkOffscreenWindow`: its
  drawing is read on every damage. It needs a display (X11 or Wayland), though no window opens on it.
- **Windows.** WebView2's visual hosting (`CreateCoreWebView2CompositionController`) into a visual no window shows, read
  by Windows.Graphics.Capture. `WebView2Loader.dll` (Microsoft's, BSD licence) goes beside the program; the engine is the
  system's. Keys go through the DevTools protocol, as WebView2 takes them from a window alone. What it must write
  goes in the directory `toolkit-web` is given, the install's cache.
- **macOS.** WKWebView in a window that is never shown, read with `takeSnapshot`, which tells of no change: it is read as
  the person does something and up to 60 times a second while the page changes, then down to 4 times a second. The
  page is served under a scheme of the program's own, as WKWebView gives a text and the files beside it together no other way.

A JVM program writes `toolkit-web` out of its classes into its install's cache (`toolkit.shell.PackedProgram`); a native
program has it in its own directory, where its packaging puts it from toolkit-webview-native's jar
(`toolkit/web/native/<system>/`).

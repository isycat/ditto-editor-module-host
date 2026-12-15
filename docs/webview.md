# The system's web view (HOST-WEBVIEW)

The owner, 12-14: "we don't ship a browser, that much is for sure". A web page shows in the system's own engine
(WebView2 on Windows, WKWebView on macOS, WebKit on Linux), in a process of its own, as one of a document's views
(document-views.md), for every program on the host: dittoCODE's HTML preview (IDE-145), HTML in other programs' editors.
Compose has no web view; the libraries that add one on the desktop bring Chromium (KCEF) and run on the JVM only.

This is the design; nothing below is built yet. Claims marked *measure* are not yet tried here.

## The bar

- The page shows as the person's browser shows it: CSS, pictures, scripts, fonts, at the window's scale.
- It is one of the host's views: everything the host draws over it (menus, completion, the mode bar's choices, tips,
  a dragged tab) shows over it, as over any other view. It scrolls, resizes and hides with its view, in the same frame.
- Frames at the display's rate while the page animates; none while it is still.
- Pointer, wheel, keys, text input (IME), focus and the pointer's shape pass both ways as they would in a browser.
- The engine crashing or killed leaves the program running; the view says so and starts it again.
- The page reaches nothing the person didn't open: links leave through `toolkit.shell.Outside`, as the Markdown
  preview's do; the page's own files load from its directory.
- Linux, Windows and macOS alike, in the JVM program and the native one; on the web (wasm) the page is an iframe.

## Two ways to show it, and the choice

1. **A child window over the view.** Each system's usual embedding: the engine's own window placed over the view's
   bounds. Simple and full rate, but it is drawn above the whole Compose window: the host's popups (menus, completion,
   choices) are layers inside that window, so the page would hide them. Fixing that means every popup becomes a window
   of its own while a web view shows, which is a second way of drawing popups. It fails the second line of the bar.
2. **Pictures the engine draws, shown by the host.** The engine draws into GPU memory shared with the host, which
   shows it like any other picture (`toolkit.ui.host.SharedView` already shows a Vulkan producer's pictures this way,
   on all three systems), and the host forwards input to it. This meets the bar, and it is the same mechanism the
   process views need (HOST-DOCUMENT-VIEWS: a module's own process drawing at full rate with raw input, the Doom bar).

The choice: 2, built once for process views and used by the web view. Where a system offers no way to get the
engine's pictures (macOS, below), 1 is that system's fallback, with the popups question answered then.

## Each system

- **Windows, WebView2.** `CreateCoreWebView2CompositionController` (visual hosting): the page is drawn by Edge's own
  processes into a composition visual the host owns (`RootVisualTarget`), with no window of its own; input goes in
  through `SendMouseInput` / `SendPointerInput`. The visual's frames are read as D3D11 textures with Windows.Graphics.Capture
  (`GraphicsCaptureItem.CreateFromVisual`). Microsoft's own WPF `WebView2CompositionControl` works this way and warns of
  a lower frame rate and of DRM video not showing. *Measure:* frame rate and delay at 60 and 144 Hz; keys and IME with
  the controller's parent a hidden window of the helper. The D3D11 texture is shared as an NT handle, which Vulkan and
  OpenGL import (`EXT_memory_object_win32`, D3D11 image handle type).
- **Linux, WebKit.** WPE WebKit's platform API (WPEPlatform) has a headless display whose pictures are DMA-BUFs, which
  Vulkan and OpenGL import as file descriptors. *Measure:* which distributions package WPE with WPEPlatform (WebKitGTK
  is more often installed; it can draw a view into a GTK 4 offscreen snapshot, also as DMA-BUF textures, as the
  second choice); the engine is the system's package, never ours.
- **macOS, WKWebView.** No supported way to have WKWebView draw anywhere but on the screen: it draws only while in a
  window on the screen, `takeSnapshot` is too slow for frames, and `CARenderer` into a Metal texture is reported to
  give a blank page on some versions. *Measure* `CARenderer` with an IOSurface-backed texture on current macOS first;
  where it fails, macOS takes way 1.

## The process

The engines already run pages in processes of their own; the host still keeps the engine's controller out of its own
process, in a small helper program per system (C, or Kotlin/Native where the system's API allows), so that a hung or
crashing controller (WebView2 runtime updates, a GPU reset) never takes the program with it. Host and helper talk over
a local socket: the view's size and scale, input, the page to show and its changes, the pointer's shape and the
links the person follows back.

Pictures cross the process line as handles: an NT handle duplicated into the host (Windows), a file descriptor sent
over the socket (Linux, `SCM_RIGHTS`), an IOSurface by its Mach port (macOS). `SharedPictures` gains a producer in
another process; the consumer side (`SharedView`) does not change, and the native frame gets the same consumer.

## The view's API (editor-module-api-ui)

A module asks for a web view with the page's text (or file) and the directory its files come from; the host gives the
view, its process and its input. Changing the text reloads the page keeping its scroll (Preview follows typing);
Split asks the page to show a source line's element (IDE-145, through a small script the helper injects).

## Steps

1. Process views: `SharedPictures` across processes, input forwarding, a test producer process animating at the
   display rate (the HOST-DOCUMENT-VIEWS accept: frame times measured, held keys and raw mouse echoed, killing it
   leaves the program running). Linux first, here in the cloud on Mesa; Windows and macOS on their machines.
2. Windows web view helper (WebView2 + capture), measured against the bar.
3. Linux web view helper (WPE or WebKitGTK, after measuring both); macOS after measuring `CARenderer`.
4. dittoCODE's HTML module (IDE-145) uses it; then other programs' editors.

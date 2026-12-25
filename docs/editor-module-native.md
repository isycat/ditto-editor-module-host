# The host and frame as native desktop programs (IDE-64)

12-08: the IDE core, the host and the frame are multiplatform and native. IDE-63 made the module API, the
host's core and the toolkit build for Kotlin/Native and load native modules (on macOS, where Compose's UI is published
for native). This file is the design for drawing the host's standard look (`editor-module-frame`) in a Kotlin/Native
program on Linux, Windows and macOS, the picture identical to the JVM host's.

## The bar

- **Looks:** the native program's window is pixel-identical to the JVM host's for the same state, size and scale:
  the same picture hash, on each system (Linux, Windows, macOS).
- **Start:** first frame sooner than the JVM single-file program on the same machine, measured as the IDE's start is
  (`--timed`, median of 10 interleaved runs).
- **No blank window:** a window appears with its first frame drawn (Windows holds it cloaked until the frame is painted on it with GDI; X11 draws as
  soon as it is mapped). Should one be seen before that, it is filled dark or light as the system's programs are.
- **Code:** the host, the frame and the modules are the same Compose code on the JVM and native; no second UI.
- **Platforms:** Linux, Windows and macOS together, each run on its own CI runner before it lands.

## What exists (measured 12-08 from Maven Central; the host builds with Compose 1.12.2 and skiko 0.150.2, the latest are 1.13.0 and 0.156.1)

| Artifact | linuxX64 | mingwX64 | macosArm64 |
|---|---|---|---|
| Compose runtime (`org.jetbrains.compose.runtime:runtime`) | published | published | published |
| Compose UI, UI text and graphics, foundation | not published | not published | published |
| skiko (Skia's Kotlin binding) | published | not published | published |

Compose UI for macOS is common code (`commonMain` 275 files, `skikoMain` 116, shared with the JVM desktop and the
browser) plus 26 macOS files (window, key and pointer events, clipboard, text input, drag and drop). Foundation:
393 common, 152 skiko, 37 macOS. UI text: 9 Darwin files (fonts). The JVM desktop draws through the same `skikoMain`
code and the same Skia, and has desktop files of its own besides: the scale, font loading, the system's fonts and
their fallback, the rasterisation defaults, text input. Those, not macOS's, are what the native counterparts follow.

The JVM host draws through toolkit-ui, not stock Compose Desktop's surfaces: OpenGL through WGL on Windows and EGL on
Linux, Skia on Metal in a CAMetalLayer on macOS (platform-code.txt, seam interface-gpu).

The host's common code imports 178 Compose declarations: 22 of the runtime, 156 of UI and foundation.

## Options

### A. Compose's own UI on Skia, built for linuxX64 and mingwX64

Build Compose's `ui`, `ui-graphics`, `ui-text`, `foundation` (and what they depend on) from Compose's sources at the
release we use, with linuxX64 and mingwX64 added beside macOS: the common and skiko code as it is, and per system the
files macOS has its own of (window, events, clipboard, text input, fonts). Linux uses the published skiko; Windows
needs skiko's Kotlin/Native layer for mingwX64.
Published to repo.isycat.com under our own group (`com.isycat.compose`), rebuilt for each Compose release we take.
Since 1.13.0-17 a build names `com.isycat.compose:foundation` for every target: Linux and Windows get these libraries,
the others JetBrains'. Only macOS' skiko needs a rule still (`SkikoOnMacos`).

- Looks: the same Compose code and the same Skia as the JVM host. Identical where Skia draws through the same backend
  as the JVM host: OpenGL through EGL on Linux, through WGL on Windows, Metal on macOS (the JVM host's, toolkit-ui).
- Start: no JVM, no class loading; Skia and the GPU context as the JVM host makes them.
- Cost: a build of Compose's UI for two more targets, kept with each Compose release (a lasting cost: JetBrains is
  asked first whether they plan these targets). Skia for Windows is the largest risk: its CPU paths (glyphs,
  tessellation, antialiasing) follow the compiler and its flags, so it is built as skiko's Windows release builds it
  (the same Skia, compiler and flags, one skiko version for both hosts) behind a C interface the mingw program links,
  not rebuilt with Kotlin/Native's own clang.

### B. An engine's own Compose UI, made engine-free

A game engine's in-game UI (474 files, 55 k lines) is its own implementation of Compose's UI and foundation APIs over
Compose's runtime, for every target, drawn on the engine's GPU and held to Jetpack's pictures. Made engine-free (its
node, layout, text and drawing without the engine's GPU, scene and render modules) with a renderer per system.

- Looks: held to Jetpack's pictures within 2 of 255 and antialiasing (CasesComparisonTest), not identical. Fails the bar.
- API: it has 108 of the host's 156 UI and foundation declarations; 48 are missing (gestures, popups, key events,
  layout coordinates, SelectionContainer, PathEffect...), and the code editor's text layout more.
- Cost: a second UI the host and modules must also be checked against.

### C. Skia without Compose's UI

The host and every module are Compose code: drawing them without Compose's UI means a second UI. Not considered.

### D. The JVM host compiled ahead of time (GraalVM native-image)

Identical pictures and a fast start, but the program is still JVM code: it links no Kotlin/Native module and the
host and frame are not Kotlin/Native, which is what is asked. Not chosen; it stays a way to speed the JVM program.

## Decision

**A.** It is the only option that can be pixel-identical: the JVM host's picture is Compose's UI drawn by Skia, and A
draws the same code with the same Skia through the same GPU backends. It keeps one UI. B is a second implementation
that is close but not identical by design.

## Plan

1. **macOS** (no build of Compose needed): a native program of the frame (`editor-module-frame` macosArm64) showing
   editor-module-sample; its picture hashed against the JVM host's on the macOS runner; start measured.
2. **Linux:** Compose UI, UI text and graphics and foundation built for linuxX64 against the published skiko; the
   window on X11 and Wayland through EGL (the JVM host's toolkit-ui seams as Kotlin/Native); fonts through fontconfig.
   Picture hash and start on the Linux runner and in the cloud (Xvfb, Mesa).
3. **Windows:** Skia as skiko's Windows release builds it, behind a C interface, and skiko's Kotlin/Native layer for
   mingwX64 over it; then Compose as for Linux; the window through Win32
   and WGL; fonts through DirectWrite. Picture hash and start on the Windows runner.
4. Each system's window host is a seam with three implementations (platform-code.txt), as the JVM host's is.

Each step lands when its system's picture hash equals the JVM host's, compared as the same frame on the same machine:
the same driver, scale, size, surface format, colour space and sample count; the frame clock, caret blink and
animations held still. The text stack is the JVM host's: the same font manager and its settings (FreeType with
fontconfig on Linux, DirectWrite on Windows, Core Text on macOS), the same FreeType and HarfBuzz as skiko carries,
and the same hinting and subpixel defaults. On macOS the native window takes toolkit-ui's Metal layer settings
(pixel format, colour space), not skiko's own layer's. Accept (backlog IDE-64): the chosen path draws
the host's standard look on linuxX64, mingwX64 and macosArm64 identical to the JVM picture.

## Open questions, checked as the plan reaches them

- Whether Compose's UI sources build for linuxX64 with the macOS files' counterparts alone, or need more (step 2's first check).

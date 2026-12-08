# Frames, threads and modules on every platform (IDE-67)

Isabella, 12-08: the host and the frame run on the web (wasm), the JVM and native, on macOS, Linux and Windows, and take
editor modules built for any of those. "We don't always have JVM." "I can build a native app and use an editor module
that is native or jvm ... and deploy app for web." dittoCAD uses this host and deploys to the web.

So the rules for frames and threads are common code, with no JVM, AWT or browser in them, and each platform gives only
a thin adapter. The JVM is one platform among four, not the design the others copy. This file is the design and its
decisions; the review it acts on is Fable's (/mnt/project-files/ide/frame-scheduling/review.md).

## What went wrong (12-08)

dittoCODE on Windows froze with File › Open recent open: AWT's thread and the pacing thread handed frames to each other
non-stop, each frame drawing nothing (30 thread dumps, no application code in any). The pacing waited for the screen
only after a frame that presented a picture, so anything that asked for frames without drawing ran both threads flat
out: a hidden window with changes to draw (measured 24,751 frames a second), or the frame clock awaited in a loop with
nothing drawn (16,586). The tests never ran that branch: off the screen, frames were always paced by time. The native
Linux loop repeated the rule: it drew and swapped every turn while anything awaited the frame clock.

## The frame scheduler (`toolkit-frames`, common code)

One `FrameScheduler` per program, in `commonMain` of `toolkit-frames`, which knows nothing of Compose, windows or any
platform. All its state lives on the interface thread; `request()` may be called from any thread.

```kotlin
fun interface RefreshClock { fun tickOnce(onTick: () -> Unit) }   // once, on the interface thread, at the next refresh
class FrameScheduler(ui: CoroutineScope, refresh: RefreshClock, frame: (nanos: Long) -> FrameEnd)
    fun request()                                 // any thread: one frame however many asks
class FrameEnd(val drew: Boolean, val again: Boolean)
```

Rules, each a unit test with a hand-stepped clock:

1. **A frame starts only from a tick.** After a frame, wanting another arms the clock for the next refresh, whatever
   the frame drew. Never at once.
2. **Never faster than the refresh**: a tick less than one refresh interval after the last frame began waits out the
   rest on a timer, whatever the clock returned (a `DwmFlush` that returns at once, a clock gone wrong). After a rest
   longer than an interval the frame runs at once, so input after a rest has no added latency.
3. **Idle arms nothing**: no thread wakes and no timer runs while no frame is wanted.
4. **Back pressure**: the clock is armed again only after the frame ends; many requests make one frame.
5. **A window that cannot draw is outside the frame**: hidden, not yet shown or iconified, it is not drawn and cannot
   keep the scheduler armed. Its changes are kept, and it asks for a frame as it shows again.
6. **The scheduler keeps counts** (frames, frames drawn, frames that drew nothing and asked again) and records once, in
   the crash context, what keeps asking when frames have drawn nothing for two seconds.

## What each platform gives

| | Interface thread (`ui` scope) | Refresh clock | Presenting |
|---|---|---|---|
| JVM (AWT) | `Dispatchers.Swing` | Windows: a thread blocked in `DwmFlush`; X11: Present (`X11Vblank`); macOS: the display link; else a timer | each window's surface, unsynchronised, one wait for all |
| Native Linux | the window loop's queue (`DesktopNativeMainThread`) | Present on the window, else a timer | GLX swap, interval 0 |
| Native macOS | the main queue | `CADisplayLink` / `CVDisplayLink` | Metal layer |
| Native Windows | the window loop's queue | `DwmFlush` thread | WGL swap, interval 0 |
| Browser (wasm) | the page's one thread | `requestAnimationFrame` | the canvas, as the browser composites it |
| Tests, off the screen | the platform's | a timer, or a hand-stepped clock | as above |

Off the screen is another clock, never an `if` in the pacing. A platform adapter is the clock and the thread's
dispatcher; the frame's work (advance the one composition clock, lay out and draw each window that changed, present)
is common, over a small `FrameWindow` interface (`canDraw`, `wantsFrame`, `draw(): Boolean`) that each platform's
window implements.

## Rules for interface code

- `withFrameNanos` is for an animation that draws, or one wait for the next layout. Never a loop waiting for a
  condition and never the pump for background work, which runs on its own coroutine and invalidates when it has a
  result. A retry after a frame has a bound.
- Gate idle checks (`InterfaceRestTest` on the JVM, the same check on each native and browser target CI runs): after
  settling, no frames and about no CPU for two seconds with a document open, with a menu and its submenu open, and with
  a hidden window that has a redraw pending.

## Editor modules across runtimes

The module API (`editor-module-api`) is common code, so a module is written once and its author chooses its targets.
The API stays identical for module authors whichever kind they build; what differs is how a host runs it.

1. **Same runtime, same process.** A module built for the host's own target runs in the host's process and draws in its
   composition: on the JVM found by `ServiceLoader`, on native and wasm linked into the program by its build (they have
   no class loading). This is how a host runs a multiplatform module on every target, and the only way on the web.
2. **Another runtime.** A module whose part (or whole) is built for another runtime than the host's: a JVM-only module
   in a native host, a native-only one in a JVM host. Two ways are on the table, and the choice is made by a prototype
   and its measured cost (landing 9), not before:
   - **A bridge in the host's process** (Fable's `ModuleBridge`): the API splits into declarations (data and `suspend`
     calls, no Compose: document types, commands, keys, documents, services) and content (Compose, always in the
     host's runtime). A module's interface is common code in the host; its JVM-only or native-only part runs in its
     own runtime in the same process, a JVM started through JNI's invocation interface or a native library a JVM
     loads, its calls carried by the bridge. To measure: the embedded JVM's start time and memory in a native host.
   - **A module process**: the other runtime in a process of its own, the API's calls as messages over a pipe, and its
     views drawn there into GPU surfaces the host shows (the shared surfaces moonshine's engine views use), input sent
     back. Isolates a module's crash; costs a message protocol, the shared surfaces and input forwarding. To measure:
     a view's latency and frame cost across the process.
   Either way the API stays the same for module authors, a module that draws only through common code needs neither,
   and a module whose interface itself is JVM-only (form 3 in the review) is a stopgap for porting, never the goal:
   its popups, focus and text input cannot be the host's own.
3. **The web.** A browser runs wasm alone, so a web build of a host app takes multiplatform modules with a `wasmJs`
   target, linked into the page (case 1). Its build refuses a module with no `wasmJs` target, saying which.

### dittoCAD's path

dittoCAD's modules are multiplatform (`commonMain` plus `jvm`, `wasmJs`, and the native targets it ships), on
`editor-module-api` and `editor-module-host` from repo.isycat.com. Its web build links them into the page with
`runBrowserEditor(program, modules)`; the frame draws into one canvas, frames come from the common scheduler on
`requestAnimationFrame`, files go through the browser's `FileStore`, dialogs through `BrowserDialogs`. Nothing on that
path is JVM-only. Its desktop builds are the same modules in the JVM or native host (case 1), and a JVM-only module of
someone else's runs there through case 2.

## Landings

1. `toolkit-frames` (common, every target): `FrameScheduler`, `RefreshClock`, the timer clock, the stepped test clock,
   and their unit tests. The JVM host (`InterfaceFrames`) on it, with its clocks as adapters. Interim fix before it:
   host cc1e80d (frames that drew nothing paced; hidden windows ask for none).
2. The idle checks in the gate on the JVM (Linux, Windows and macOS CI), and the IDE's frame clock loops
   (`MarkdownLive.reveal`, `CodeView` grammar pump) given bounds or moved off the frame clock.
3. The native loops (native-frame branch) on the scheduler: one composition for all windows, swap interval 0, one
   refresh wait, a window drawn only when it changed; the idle checks on each native target.
4. The browser frame on the scheduler with a `requestAnimationFrame` clock, and its idle check in headless Chromium.
5. Fable's order continues (review.md): native close through `quit` and entries a target cannot do hidden; one input
   router with text owned per window; one `EditorSession` (one close path, recovery and log seams); one common
   `EditorFrame`; a `WindowSystem` seam (AWT, X11, Win32, AppKit, the browser canvas) with Windows native; the API
   split into declarations and content; the bridge for another runtime, prototyped and measured first (case 2);
   `toolkit-ui` split.

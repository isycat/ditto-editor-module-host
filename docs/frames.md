# Frames, threads and modules on every platform (IDE-67)

12-08: the host and the frame run on the web (wasm), the JVM and native, on macOS, Linux and Windows, and take
editor modules built for any of those. "We don't always have JVM." "I can build a native app and use an editor module
that is native or jvm ... and deploy app for web." dittoCAD uses this host and deploys to the web.

So the rules for frames and threads are common code, with no JVM, AWT or browser in them, and each platform gives only
a thin adapter. The JVM is one platform among four, not the design the others copy. This file is the design and its
decisions and architecture review.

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
2. **Never faster than the refresh, never slower**: a tick the clock waited for is a refresh, and the frame runs at it,
   at whatever rate the screen refreshes (a 240 Hz screen gets 240 frames a second). A tick given at once (a `DwmFlush`
   that returns at once, a clock gone wrong) less than half a refresh after the last frame began waits out the rest on a
   timer. The refresh's length is measured from the gaps between ticks the clock waited for (`RefreshCadence`: a low
   share of the last sixteen, never longer than the clock's own `intervalNanos`), never assumed: a fixed 60 Hz interval
   held 240 Hz screens to about 60 frames a second (12-13). After a rest longer than an interval the frame runs at once,
   so input after a rest has no added latency.
3. **Idle arms nothing**: no thread wakes and no timer runs while no frame is wanted.
4. **Back pressure**: the clock is armed again only after the frame ends; many requests make one frame.
5. **A window that cannot draw is outside the frame**: hidden, not yet shown or iconified, it is not drawn and cannot
   keep the scheduler armed. Its changes are kept, and it asks for a frame as it shows again.
6. **The scheduler keeps counts** (frames, frames drawn, frames that drew nothing and asked again) and records once, in
   the crash context, what keeps asking when frames have drawn nothing for two seconds.
7. **Idle work runs between frames** (`FrameScheduler.idle`, IDE-92b): after a frame, until the next is due (a refresh
   after the frame began); with no frame wanted, a refresh's worth each refresh until done. Urgent tasks first, a task
   out of time first again next time. It asks for no frame, and nothing runs when nothing waits, so rule 3 holds.
   At rest, a task that gives back time as too short is offered twice as much each refresh until it runs, it alone:
   Compose makes a row only in more time than its kind took on average, and only a row made changes the average, so one
   row that stalled for longer than a refresh kept every later one from being made between frames (12-22).
   Compose's prefetch (lazy lists composing their next rows) comes through it: `IdlePrefetch` is each window's
   `PlatformContext.prefetchScheduler` on the JVM, and each native window's through compose-native's `windowPrefetch`
   (`ComposeNativeFrames`). macOS's native window and the browser's page are paced by Compose's
   own loop, which gives their lists no prefetch: `IdlePrefetched` around their content does, a refresh's worth after
   each frame that asks. Lists in their popups, layers of their own, still have none.

## What each platform gives

| | Interface thread (`ui` scope) | Refresh clock | Presenting |
|---|---|---|---|
| JVM (AWT) | `Dispatchers.Swing` | Windows: `DwmFlush` on a thread of its own, a tenth of a second at most (`BoundedWait`); X11: Present (`X11Vblank`); macOS: the display link; else a timer | each window's surface, unsynchronised, one wait for all |
| Native Linux | the window loop's queue (`DesktopNativeMainThread`) | Present on the window, else a timer | GLX swap, interval 0 |
| Native macOS | the main queue | `CADisplayLink` / `CVDisplayLink` | Metal layer |
| Native Windows | the window loop's queue | `DwmFlush` on a thread of its own, a tenth of a second at most | WGL swap, interval 0 |
| Browser (wasm) | the page's one thread | `requestAnimationFrame` | the canvas, as the browser composites it |
| Tests, off the screen | the platform's | a timer, or a hand-stepped clock | as above |

No wait for the screen may be without end: one that did not return in time (a `DwmFlush` that hangs) is left where it
is, and the frames go by time until it returns.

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
   - **A bridge in the host's process** (`ModuleBridge`): the API splits into declarations (data and `suspend`
     calls, no Compose: document types, commands, keys, documents, services) and content (Compose, always in the
     host's runtime). A module's interface is common code in the host; its JVM-only or native-only part runs in its
     own runtime in the same process, a JVM started through JNI's invocation interface or a native library a JVM
     loads, its calls carried by the bridge. To measure: the embedded JVM's start time and memory in a native host.
   - **A module process**: the other runtime in a process of its own, the API's calls as messages over a pipe, and its
     views drawn there into GPU surfaces the host shows (shared surfaces, as an engine's views use), input sent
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

1. Done (128f3fc): `toolkit-frames` (common, every target): `FrameScheduler`, `RefreshClock`, the timer clock, the
   stepped test clock, and their unit tests; the JVM host (`InterfaceFrames`) on it. Measured on Linux (Xvfb): idle 0
   frames/s at 0.0% CPU, a submenu open 0, an awaited frame clock that draws nothing 60/s at 1.3% (was 16,586/s at 94%),
   a hidden window whose content changes 0.
2. Done (afcfc62): Preferences, the shortcuts and the unsaved-work prompt in common code; the browser's page asks
   before it closes with work unsaved; entries a target cannot do (detaching a panel where there are no windows) hidden.
3. Done (ace0a79, f254d9f): `InputRouter` in common code, one key order on every target; `TextFocus` per window.
   Every window has its own: a dialog too (`WindowOfItsOwn`), and a panel in a window of its own routes its keys as the
   others do. Where keys come through Compose alone, the window's content has the keyboard while nothing in it has.
4. Done (98ca8a5, 8c3eb1a): `EditorSession` and `sessionHome` on every target; Quit waits for the kept work without
   blocking (`HostPlatform.finish` gone); `HostRecovery` in common code over `FileStore`, with `Runs`: processes on the
   desktop (`toolkit.shell.Processes` on native), each browser tab its own run held by a Web Lock.
5. On the native-frame branch, until Windows native: the Linux loop on the scheduler at X11 Present's refreshes, swap
   interval 0 (Xvfb: 2 frames in 8 s idle, both at start; 62 frames in 4 s of pointer motion); its keys through
   `InputRouter`; `EditorSession`; the window manager's close through Quit. macOS: Quit from the menu asks; its window's
   close button, next, checked on a Mac.
6. Done: the browser's idle check in headless Chromium (CI's Linux job, `.github/scripts/browser-shot.mjs`): it counts
   the animation frames the page asks for and the WebGL draw calls it makes. Compose's page already asks only when
   something changed: starting, 1 frame and 10 draw calls; at rest on the start and in a note, 0 and 0 in 4 s. The page
   moves onto the common scheduler with the browser canvas's `WindowSystem` adapter (8).
7. Done (0503145): one log store on every target: `FileStore.appending` (the JVM's and the C library's write each line
   through before it returns; Windows' `WriteFile` with no buffer of ours; the origin's files in order as the browser
   can) under a common `LogFile`, a file a run named by `systemRuns`.
8. Next steps: one common `EditorFrame`; a `WindowSystem` seam (AWT, X11, Win32, AppKit, the
   browser canvas) with Windows native; the API split into declarations and content; the bridge for another runtime,
   prototyped and measured first (case 2); `toolkit-ui` split.

# How fast a program's window opens

What was measured and learned while cutting dittoCODE's start (12-13), for every program on the host. The numbers
are from one PC: Ryzen 7 9850X3D, NVMe disk, NVIDIA GPU (OpenGL driver `nvoglv64.dll`), Windows 11, Defender on.

## What happens before the window has a frame (Windows, native program)

| Step | Time after the process starts |
|------|-------------------------------|
| Single-file launcher draws its splash (raw pixels, no graphics API) | 12-16 ms warm, 42-54 ms for a new exe whose file is not in memory |
| Program setup (the program's own objects, preferences, keys) | about 30 ms warm, 100 ms cold |
| Skia's font manager | 10-25 ms |
| Window created | |
| OpenGL driver: `ChoosePixelFormat`, `wglCreateContext`, first `wglMakeCurrent` | 140-200 ms in an empty program; 200-290 ms in dittoCODE |
| First composition and text layout (a Markdown file) | 40-165 ms |
| First flush and swap | up to 100 ms cold |

The OpenGL driver is most of it. The driver loads its own libraries and checks their signatures (`wintrust`,
`imagehlp`) in every new process. Direct3D is no faster here: `D3D11CreateDevice` 190-204 ms, `D3D12CreateDevice`
215-305 ms, against 136-191 ms for OpenGL in the same test program.

## What compose-native does about it (revision 8)

- The window is cloaked (`DWMWA_CLOAK`) until its first frame is on it (revision 5). An OpenGL swap into a window
  that is cloaked doesn't reach it in time: on the person's desktop the window showed grey at every start. So the first
  frame is painted with GDI while the window is still cloaked, and only then is the window shown (revision 7).
- The driver's setup runs on a separate thread (`OpenGlSetup`, mingwMain). Until it is done, the window's frames are
  drawn by Skia on the CPU and put on the window with `SetDIBitsToDevice` (`SystemWindow.openGlReady`,
  `showPixels`). When the context is ready, the window draws again through OpenGL. dittoCODE's first frame went from
  258 to 129 ms warm and 247 to 133 ms cold.
- Since compose-kmp 1.13.0-16 that thread works on a window of its own that is never shown, and the main thread gives the
  program's window its pixel format. On the program's window, Windows' `opengl32.dll` now and then refused
  `ChoosePixelFormat` (error 50) or never came back from it, as the main thread showed or moved that window meanwhile:
  67 crashes and 7 freezes in 2,144 starts on GitHub's machines, none in 2,144 since (EDITOR-65). A window opens as
  fast as before.
- A program can hold the first OpenGL frame back until work of its own has ended (`runWindow(openGlAfter = job)`,
  compose-kmp's `windowsOpenGlAfter`; EDITOR-127). Some graphics drivers are one library for OpenGL and other graphics APIs,
  and find what they stored for a program's other drawing only if they hear of that drawing before the window's first OpenGL
  program is compiled. The window opens as early as without it, on CPU frames; nothing waits on the main thread, and work
  that hangs is waited for 10 seconds at most.
- CPU frames differ from OpenGL ones by up to 11/255 on text edges, for the first ~150 ms. Every OpenGL frame is
  the same as before, pixel for pixel.
- On Linux, GLX is ready as the window opens, so every frame goes through OpenGL. macOS and the web don't use this
  code.

Every program on the host gets this with nothing to turn on.

## A start that never ended (Windows, native program)

About 1 start in 1,000 hung for good, as Kotlin 2.4.21's collector started its finalizer thread while other threads
came and went (EDITOR-95; the deadlock is told at `FinalizerThread.mingw.kt`). editor-module-host now collects once
before `main`, so that thread is there before the program has any other. A program has nothing to call, also one that
starts threads before `runEditor` or `runWindow`. Linux and macOS don't have the fault.

## A second window (a project browser, then the editor)

A program that shows one window and then another pays for a window twice: the system's window, its OpenGL context, its
first frame. `OwnWindow.become` (`WindowContents`, native programs) turns the open window into the next one instead:

1. The new content is composed, laid out at the size it comes to and drawn under the old content, in one frame that
   still shows the old one. This is the long part, and the window shows no other frame meanwhile.
2. Between frames, the window's caption, place and size change together. On Windows the window draws within the change
   (`WM_SIZE`), right after one of the compositor's frames (`DwmFlush`), with the system's animation off. On X11 the
   window manager is asked, and the old content stays until it has given the size. On macOS AppKit changes the frame at once.
3. The first frame at the new size shows the new content alone, already laid out. The old content leaves the composition.

`NothingBlankTest` watches the window's pixels on X11 while it changes: the old colour, then the new one, never another.
What a program loads for its next window goes off the main thread, before `become` or beside it.

`OwnWindow.prepare` does the first step before the person asks: the next content is composed and laid out in the time
between the window's frames, while the window shows and answers with what it has, then drawn once off screen at its final
size (Linux, Windows), and `NextWindow.become` then only has to change the window: step 1 falls away. Compose may stop between two composables, not within one, nor within the layout, so the
layout may hold one frame of the first content up. Until it shows, `OwnWindow.seen` is false in the next content.

A sample editor (debug build, Linux, drawn in software, 12-23): 86-126 ms from the click prepared, 186-247 ms not; the first
content's longest frame meanwhile was 111 ms.

The drawing off screen is needed because step 1's drawing makes nothing. The cover between the two contents fills the
window, so Skia is taken to drop what was drawn under it, and the GPU's programs and the glyphs were made in the first
frame at the new size, after the click. A note open in the standard frame (debug build, Linux, drawn in software, 1600 x 900,
4 runs each): 84-89 ms from `become` to the new content alone before, 28-48 ms since. On Windows (a build machine, OpenGL
in software, 3 runs each, 12-24): 259-337 ms before, 136-159 ms since. The drawing itself moves into one frame of the first
content. The window changes in the very turn `become` runs in: left for the next turn, a frame of the first content could
come between.

`NextWindow.become { steps -> ... }` tells a program when each step was done (`WindowStep`), for its log.

`OwnWindow.visible = false` takes the window off the screen and the taskbar without ending it: a browser steps aside for
the editor's window and comes back (`visible = true`) where opening the project failed. Its composition goes on meanwhile.
Shown again on Windows it is cloaked until it has drawn a frame, as when it opened.

## A JVM window after something else (a native browser, then the JVM editor)

A program that shows something else first makes its JVM window meanwhile: `HostWindows(..., visible = false)` (or
`AppWindow`) makes the native window, its surface and its scene (`SceneWindow.ready`), composes what it holds, lays it
out at the size it opens at (`openingSize`; maximised, what the screen leaves free) and draws it off screen, so its text's
glyphs and the GPU's programs are there. The system has no window to show: none on the taskbar, no focus, no input.
With `visible = true` the same composition shows, laid out again only where the system gave another size than expected;
`onSeen` runs once its first frame is on the screen.

On Windows, which hides a window until it has a frame (above), the window opens with a picture made before it shows
(`SceneWindow.aboutToShow`): the frame that applies `visible = true` is drawn off screen and read back, and put on the
window as it shows, not after a frame of its own. What the program changes together with `visible = true` (the title, the
document) is in that picture. Where the system gives the window another size than the picture's, its own first frame is
waited for, as before.

An empty editor in a new process, opening maximised (Linux, a virtual display, OpenGL in software, 3 runs each, 12-23): 94-112 ms
from `visible = true` to its first frame made ahead, 958-1020 ms made then.

On Windows a process that has run for a while may not bring its window to the front by itself. The one the person
clicked in lets it (`AllowSetForegroundWindow` with its process id) before it asks for the window.

## What did not help, and why

- **Driver setup on a separate thread while the main thread does its own work**, with the window waiting for the
  context: no gain (32 pairs, medians 294 vs 293 ms warm, 306 vs 325 ms cold). A separate thread started at the top of
  `main` was slower (221 vs 197 ms). The driver loads libraries, and Windows holds its loader lock while it does: the
  main thread waits on that lock whenever it loads a library or starts a thread. There is too little lock-free work to
  overlap. What does help is not waiting for the driver at all (the CPU frame).
- **Windows Defender**: a newly copied 240 MB exe waits about 75 ms before its process exists, once (16 ms for a
  400 KB launcher). A newly written 33 MB DLL loads about 11 ms slower once. That happens after each change, not at
  every start.
- **The exe's size**: the driver doesn't read the exe. A test program padded to 240 MB opens OpenGL no slower,
  with its file in memory or evicted.

## How to measure

- **Never on the person's desktop.** Start the program on a desktop of its own (`CreateDesktop`, then
  `STARTUPINFO.lpDesktop`), with a scratch home (`USERPROFILE`), and time from just before `CreateProcess`.
  A WinEvent hook (`EVENT_OBJECT_SHOW`, out of context) on that desktop timestamps each window as it is shown: the
  splash (`toolkit.splash`) and the program's window.
- **The program's own line**: `--timed` prints "first frame composed N ms after the process started".
- **Cold, without admin rights**: open each of the program's files with `FILE_FLAG_NO_BUFFERING` to drop its cached
  pages. That can't evict what other processes have mapped (system DLLs, the graphics driver), so a true cold start
  after a reboot is slower than this measures.
- **Compare alternately**: run A, B, A, B... and take medians over 10-20 pairs. A busy PC moves single runs by
  ±150 ms.
- **Profiling**: a sampling profiler (suspend the thread, `GetThreadContext`, `StackWalk64`), with symbols from the
  DLL's COFF symbol table loaded before the run, not during it.
- **Pictures of the window**: `PrintWindow(hwnd, PW_CLIENTONLY | PW_RENDERFULLCONTENT)` from a separate thread on
  the measuring desktop, saving each picture that changes, then diffing them pixel by pixel.

## What misled us

- A sampling profiler slows the main thread far more than the driver's thread, so it overstates what overlapping
  the two gains: 324 vs 444 ms under the profiler, nothing in the plain A/B.
- `PrintWindow` and window-show events on a private desktop miss what the person sees on a composited desktop. A
  blank grey window that she saw at every start never showed up in those pictures. Check looks on a composited
  desktop.
- The splash time alone looks solved (12-16 ms). What the person feels is the splash plus the wait for the
  window's first frame.
- Gradle's build cache can hand back a link built from older inputs. When comparing builds, check that the change
  is really in the exe.

# Host 0.44.0

The host takes Compose from [compose-kmp](https://github.com/isycat/compose-kmp) 1.13.0-19, which is named as any Kotlin Multiplatform library is. JVM and browser programs need no change: they get JetBrains' Compose 1.13.0, as before. Every program, those too, needs `https://repo.isycat.com` among its repositories for the group `com.isycat.compose`, where it now asks for Compose first. The README's `includeGroupAndSubgroups("com.isycat")` covers it; `includeGroup("com.isycat")` does not.

## Do this when you raise the version, if your program is native

- **Your own Compose dependencies.** For Linux and Windows, name `com.isycat.compose:foundation:1.13.0-19` where you named `org.jetbrains.compose.foundation:foundation`, and the same for `ui`, `ui-util`, `animation` and the others compose-kmp builds. JetBrains' names no longer lead to a Linux or Windows library.
- **skiko.** Where you name `org.jetbrains.skiko:skiko` for Linux or Windows, name `com.isycat.compose:skiko:0.156.1-4`.
- **Libraries drawn with Compose.** Each one a native Linux or Windows program takes has to be built for this version too. One that names `org.jetbrains.compose.foundation`, as compose-lib-ditto 1.0.4 and older do, no longer resolves there. Take the compose-lib-ditto the host brings, or a newer one, and wait for such a build of any other library.
- **`com.isycat.native`** no longer adds Compose's variants (`ComposeNativeVariants` is gone) or the Linux desktop's headers, libraries and linker options (`LinuxLibraries` is gone): Compose and the host find X11, OpenGL, fontconfig and GLib as the program runs, so it links on a machine with none of their `-dev` packages. A binding of your own that includes their headers or links them needs its own.
- **macOS.** Keep `com.isycat.native` on the program's build, or apply `ditto.gradle.SkikoOnMacos`: it takes the skiko whose text shaping frees its memory (EDITOR-67). Without it, a program gets JetBrains' and still works, but keeps memory for every text it sets.

As before, a Windows program needs `skiko-windows-x64.dll` and `icudtl.dat` beside it, which `com.isycat.native` lays there.

## If your program takes `compose-lib`, the general module, on the desktop

From 1.0.5 it no longer brings Compose's library for Linux, which every system got before. Name the one for each system your program runs on, if you don't yet: `compose.desktop.currentOs`, or skiko's `skiko-awt-runtime-<system>` as the README shows. A build that took the Linux one out can stop doing so.

## New

- Code shared by Linux and Windows can use what the host has for those two alone, as it can Compose's own `Window`.
- compose-lib 1.0.5: a faster `SuggestionList`, and shadows blurred once and kept. A letter typed in quick search lays out only the names it marks, a scroll area's hints stand at once as it opens, and tree rows can show a lock. The list doesn't tell screen readers or UI tests that it scrolls yet, so a test can't use `performScrollToIndex` on it (EDITOR-101). Give the list the same `Suggestion` objects each time it asks for one, not new ones: a row's picture is kept only for the same object.

- `EditorProgram.noticeTop` says how far under the title bar your program's notices stand, such as 8 dp under a view's
  toolbar. It is given the open documents, so it can differ with what is in front. Without it they stand 8 dp under the
  title bar, as before. They are always in the middle of the whole window, whatever panels it shows.

## Changed

- Escape closes Preferences and brings back the document that was in front before. What is typed in a search, a field, an
  open list and keys being recorded take Escape first. Every setting changed stays changed.
- Java programs: a menu, list or tooltip shows in the frame that opens it, also where that frame starts an animation, as
  a pressed button's fading does, or comes from the title bar. A part that measures itself and then changes, as a toolbar
  folding a label away, is right in its first picture. Until now both took one frame more.
  Native Linux and Windows programs show what opens in the same frame too.
- Headings keep their wide letters when a program reads the design's fonts more than once (`useDittoFonts`).
- Preferences' rows end softly a little below the page's fixed top once scrolled (EDITOR-98).
- Every floating surface (menus, popups, panels, tips) keeps presses on its blank places from what lies under it. Presses beside it go where they went.
- Native Windows programs no longer hang for good just after they start (about 1 start in 1,000). The host starts Kotlin's
  finalizer thread before `main`; a program that did so itself can leave that out (EDITOR-95).
- Windows programs no longer stand still for good while a report is written, after a crash or where the interface did not
  answer for two seconds. A report has no minidump any more, only every thread's stack, the breadcrumbs and the modules.
  `CrashReport.MINIDUMP` is gone: a program that read or named that file takes the line out. Also in 0.41.1.

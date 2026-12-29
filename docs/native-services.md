# File dialogs, crash reports, native libraries, links and AltGr in a native program (HOST-NATIVE-SERVICES)

dittoCODE becomes a Kotlin/Native program on the host's native frame (dittoCODE IDE-NATIVE-START). Three toolkit
modules it stands on were JVM only: `toolkit-ui`'s `FileDialogs` (`java.nio.file.Path`, LWJGL's nativefiledialog),
`toolkit-crash` (a JNI handler built with Zig) and `toolkit-libraries` (a loader for `System.load`). This file is the
design for each on Linux, Windows and macOS alike, one API on `toolkit.files.FilePath` for the JVM and native, the JVM's
behaviour unchanged.

## The bar

- One common API for each, which common code (dittoCODE's views, the frame) calls without knowing the target.
- Each system's own facility, no second implementation of one where the system has it: the system's file dialogs, the
  system's signals and exception filters, the system's library loader.
- Native builds need no Zig and no JNI: what is C is compiled by Kotlin/Native's own clang for its target, on the
  machine that builds the target, as any cinterop is (ziglang.org is out of reach in the cloud, and Kotlin/Native
  carries a clang for every target it builds).
- Every target compiled and tested on its own CI runner before it lands.

## 1. File dialogs: `toolkit-dialogs`

A new module, `toolkit-dialogs` (jvm, linuxX64, mingwX64, macosArm64), package `toolkit.ui` as before, so imports stay:

- `commonMain`: `FileDialogs` (`openFile`, `openFiles`, `saveFile`, `chooseDirectory`), `FileScope`, `LocalFileDialogs`
  (default `FrontFileDialogs`, which asks in the window used last) and `expect object SystemFileDialogs : FileDialogs`, the
  system's own, for where no window can draw a dialog. Every path is a `FilePath`. It needs Compose's runtime, for the composition local, and `toolkit-widgets` for the picker below.
- `jvmMain`: `SystemFileDialogs` is today's `NativeDialogs` (nativefiledialog-extended through LWJGL), moved here and renamed:
  the same dialogs, the same behaviour. The AWT window a dialog belongs to is read by `toolkit.lwjgl.AwtHandles`, moved
  from toolkit-ui's `WindowFrames` so both modules use it.
- `linuxX64Main`: xdg-desktop-portal's FileChooser over GLib's D-Bus client, moved from the frame's `PortalDialogs`
  (`parent` names the window, `x11:<id>`), with `multiple` for `openFiles`. GLib is loaded by the first dialog, with
  `RTLD_LOCAL`, and never linked: its libffi, in the whole process, crashes the libraries of a JVM in the same process
  that carry their own (EDITOR-57). A system without it has no dialog: nothing is chosen, and stderr says why.
- `mingwX64Main`: the Common Item Dialogs, moved from the frame's `Win32Dialogs` (`owner` is the window), with
  `FOS_ALLOWMULTISELECT` and `GetResults` for `openFiles`.
- `macosArm64Main`: AppKit's `NSOpenPanel` and `NSSavePanel`, moved from the frame's `MacDialogs`.

What draws in the window (`FilePicker`, `FileBrowser`, `FilesInWindow`, `WindowFileDialogs`) is `commonMain`'s as well, one
picker for the JVM and native programs, over `Disk` and `SystemPlaces` (toolkit-shell, the places each system lists). A JVM
window reads `LocalFilesInWindow` (`AppWindow`); a native one is given it (`runWindow`'s `files`), for every content it
becomes. On Linux and Windows a file dropped on the picker opens there where the window hands files over; the native macOS
window takes files dropped on it too, but none while its picker shows.
`toolkit-ui` takes `toolkit-dialogs` as an `api` dependency. The frame's `WindowDialogs` (its `HostDialogs`,
in its desktop code for the JVM and native alike) asks `FrontFileDialogs`, so the program's dialogs and its modules' are one code. The browser keeps the frame's own
`BrowserDialogs` (asked in the page).

API change for JVM consumers (host minor version): `FileDialogs`' paths are `FilePath` (`path.filePath`, `filePath.path`
convert), `NativeDialogs` is `SystemFileDialogs` (in toolkit-dialogs, which toolkit-ui brings).

## 2. Crash reports: `toolkit-crash` multiplatform

`toolkit-crash` builds for jvm, linuxX64, mingwX64 and macosArm64.

- `commonMain`: `CrashContext` (breadcrumbs: `value`, `trail`, `snapshot`, `read`, `describe`), over `CrashMemory`, the
  fixed records' bytes (JVM: a direct `ByteBuffer`; native: the mapped file's memory), the same layout crash.c reads;
  `CrashKind`; and `expect object Crashes` with what every program calls: `context`, `native`, `install(app)`,
  `ended()`, `exception(failure, ends)`, `crashOnPurpose(kind)`. The JVM's `Crashes` keeps every member it has
  (`Path`s, Java threads, hs_err gathering) beside them, unchanged.
- The handler, `crash.c`, gets a C interface (`crash.h`: install, retarget, report, crash on purpose) and keeps every
  system's code; what talks to the JVM (`JNI_OnLoad`, the `Java_toolkit_crash_*` entry points, the reporter thread
  attached to the JVM, Java threads' stacks) is built only into the JVM's library (`TOOLKIT_CRASH_JNI`). The JVM's jar
  is built as today (Zig, every system's library in the jar), so the JVM's behaviour does not change.
- Native: `crash.c` is compiled with Kotlin/Native's own clang for each target into a static library
  (`ditto.gradle.KonanClangLibrary`, `libtoolkit-crash.a`), which `toolkit-crash/src/nativeInterop/cinterop/crash.def`
  binds through `crash.h` and the program links. No Zig, no JNI, no library file to find. (cinterop's own
  `-Xcompile-source` needs the legacy indirect call mode, so it is not used.) With no JVM handler behind it, every crash
  signal on Linux and macOS (`SIGSEGV`, `SIGBUS`, `SIGILL`, `SIGFPE`, `SIGABRT`) is reported first and then passed on as
  before; on Windows the same unhandled exception filter and vectored handler as the JVM's. The run's directory, its
  lock and its breadcrumbs' file mapped into memory are the JVM's layout (`running/<pid>/session.lock`, `session.txt`,
  `context.bin`), so a launch gathers a native run that was killed outright as it does a JVM run's. An exception no
  code catches goes to Kotlin/Native's unhandled exception hook, which writes its report (`Crashes.exception`); the
  runtime's abort that follows is added to that same report ("Then the native crash handler saw: ..."), never written
  over it.
- Windows' minidump of a crash (`minidump.dmp` beside `report.txt`, tens of kilobytes) is written by another process
  (`dump.c`), as `MiniDumpWriteDump` can stop the process it runs in for good. That process dumps a snapshot
  (`PssCaptureSnapshot`), so the crashed one is not held meanwhile, and is ended after 20 seconds. A JVM starts `toolkit-dump.exe`, which rides
  beside the handler's library; a native program starts itself again with `--toolkit-crash-dump`, which never gets to its
  `main`; one that runs as a library in the single-file launcher starts that launcher so,
  which alone exports `toolkit_dump_linked`: an export marked in `libtoolkit-crash.a` would end the linker's exporting of all
  a program's library has, its `toolkit_program_main` too. A report of a run that goes on
  (`Crashes.report`) has no minidump.
- On Windows a native program's own functions are named from the COFF symbol table in its file, which dbghelp does not read.
- An exception a coroutine failed with, which the program lives on after, is kept as a record already seen (the first 5 of a
  run), not as what ended the run.
- The breadcrumbs' header says when they were last written, as Windows leaves the mapped file's own time at the start's. A
  native window's watch renews it every 5 seconds (`CrashContext.alive`), so a killed run's last sign of life is near its end.
- Every thread of a native program on Windows keeps 64 KB of its stack for the handler of a stack overflow, from a thread
  local storage callback. On Linux and macOS the main thread alone has another stack for it: a worker's overflow leaves no
  report of its own there, only what the next launch gathers.
- `Crashes.aborts` is the address of a C function, `void (const char *reason)`, that reports the reason and ends the process.
  Rust's abort passes every handler on Windows (`__fastfail`), so a library takes it at its start and its panic hook calls it
  where the panic cannot unwind. A hook hears of panics that are caught later too: those must not call it.
- The run's log says who asked the program to end and that it ended well (`RunEnd`), and that a native program's window has
  not answered for 10 seconds (`AnswerWatch`), whose report with every thread's stack is kept as it happens and shown on the
  next start. A system dialog or a window being moved is no freeze.
- Where reports go: `crashes/<app>` in the product's directory (`Product.home()`), or `TOOLKIT_CRASH_DIRECTORY` where set
  (tests); the JVM's as before. Nothing in AppData, nothing in the system's temporary directory.

Gathering natively takes what the run itself kept: its report where the handler wrote one, else its session and
breadcrumbs, with what its single-file launcher recorded of its end (`TOOLKIT_LAUNCH_RECORD`), as the JVM's gathering
does. `Crashes.report(reason)` keeps a report of a run that goes on, shown on the next launch. The JVM's hs_err file and Windows Error Reporting's copy are JVM-side today; Windows Error Reporting for a
native run is a row of its own (HOST-NATIVE-CRASH-WER).

## 3. Native libraries: `toolkit-libraries` multiplatform

`toolkit-libraries` builds for jvm, linuxX64, mingwX64 and macosArm64.

- `commonMain`: `NativeLibraries.platform()` (`windows-x86_64`, as the build names its directories) and
  `NativeLibraries.fileName(name)` (`ditto-ide.dll`, `libditto-ide.so`, `libditto-ide.dylib`), the JVM's
  `System.mapLibraryName` on every target.
- `jvmMain`: `NativeLibraries.file(owner, directory, name, beside)` unchanged.
- native: `NativeLibraries.file(name)`, the library in the program's directory (`programDirectory()`, where packaging
  puts a program's libraries, as a packaged JVM app's launcher names its own), and `NativeLibrary.load(file)`, the
  system's loader (`dlopen` with `RTLD_NOW | RTLD_LOCAL` on Linux and macOS, `LoadLibraryExW` with the library's own
  directory searched for what it needs on Windows), whose `function(name)` is an exported C function's address
  (`dlsym`, `GetProcAddress`) for the caller to call through its C type. A failure says the system's reason (`dlerror`,
  `FormatMessageW`). A library a native program loads exports C functions (`extern "C"`), not JNI's.

## 4. Links and files opened for the person: native `Outside`

The native `toolkit.shell.Outside` reveals a file in the file manager and nothing more, so a link in dittoCODE opens
nothing natively. It gets the JVM's other two: `browse(link)` (a link in the person's browser) and `open(file)` (a file
as the system opens it), behind the same `allowed` gate (a test, a check or a run off the screen starts nothing and
keeps what it asked in `refused`). Each system's own way, off the caller's thread, beside the file manager's code of the
same seam (`FileManager.<system>.kt`): on Linux `xdg-open`, as the native file manager's fallback already starts it,
which asks xdg-desktop-portal's `OpenURI` in a sandbox and the desktop's own opener (GIO's, KDE's) outside one, as
the JVM's `Desktop` does through GIO (`dbus-send` cannot give the portal's options, so the portal is not asked
directly); on Windows `ShellExecuteW` with `open`; on macOS `NSWorkspace`'s `openURL`. A `failed` callback hears
where the system could not. The JVM's keep `URI` and `Path` and gain `browse(String)` and `open(FilePath)`, so code
on either runtime calls the same two.

## 5. AltGr told apart from Ctrl+Alt natively

On the JVM, a key typed with AltGr (`{` on a German keyboard) is told apart from a Ctrl+Alt chord by AWT's
`isAltGraphDown`, so a chord bound to Ctrl+Alt does not eat the character (`swallowsChordSpace`, the host's keys).
compose-native's key events say nothing of it. Each system's own sign of AltGr goes on the native event and a common
`KeyEvent.isAltGraph` reads it on every target: on Linux the X11 event's `ISO_Level3_Shift` modifier (its state's level-3
bit, as XKB maps AltGr); on Windows a right Alt whose Ctrl is the one Windows adds for AltGr (`VK_RMENU` down with
`VK_LCONTROL` sent at the same time, as the system's own text input reads it); macOS has no AltGr (Option types the
character, and AWT says false there too). On the JVM it is AWT's `isAltGraphDown`.

compose-native's window sets the event's `isAltGraphPressed` modifier (X11: the bit the display maps ISO_Level3_Shift
to, found as AWT finds it; Windows: `VK_RMENU` and `VK_LCONTROL` held) and publishes `KeyEvent.isAltGraphPressed`,
Compose's own key event keeping its modifiers internal. With revision 3 published, toolkit-widgets' common
`KeyEvent.isAltGraph` reads it (compose-native's on Linux and Windows, AWT's on the JVM, false on macOS and in a browser)
and `chordOf`, which every key the host routes goes through, leaves out the Ctrl and Alt AltGr brings, so AltGr+7 is the
character's key, never Ctrl+Alt+7.

## 6. The opening card and the window icon natively

A native frame program draws its first window in about 300 ms, before a card of its own could show, so the card it
shows is its launcher's splash: the same picture the JVM's launcher shows (`OpeningCard.writeSplash`, drawn at the
build), so the two look the same by construction. The native `toolkit.shell.LauncherSplash` claims the launcher's run
(`TOOLKIT_LAUNCHED`: a pipe on Windows, a socket on Linux, as the JVM's) and, once the program's first window has
drawn, says `close <window>` over it, so the launcher puts the splash away under the window; with nothing said, the
launcher puts it away itself as the program ends. macOS has no launcher of the toolkit's before the program.

The window icon is one painter on every target, `appIconPainter` (editor-module-api-ui's common code), which the JVM's
`appIcon` remembers: it needs no composition, so the native window wears it from its first frame, and it draws the icon
as Compose's vector painter does, to the pixel (the vector at its drawn size into an image of whole pixels, coverage
alone for a one-colour icon, then the tint), which `AppIconPainterTest` checks for every icon at 16 to 256 pixels.
compose-native's `Window(icon = ...)` takes it: X11's `_NET_WM_ICON` at the sizes desktops pick from, Windows'
`WM_SETICON` at the system's big and small sizes, each drawn from the painter at that size. macOS shows no window's
icon, natively or on the JVM: the Dock shows the app bundle's.

On X11 every native window's class (`WM_CLASS`) is `company.program` in lower case, as `isycat.notes`
(`toolkit.files.programWindowClass`, the JVM windows' rule): the task bar groups them by it and finds the program's
desktop entry whose `StartupWMClass` it is. The entry a native program writes for its file types names it, and the
program's icon, where `<program>.png` is beside the program or in its `lib`; without one it names neither, as the desktop
would show an empty icon over the window's own. A program that sets Compose's `windowsAppId` before its first window
keeps its own, which its entry must then name itself.

compose-native sets a window's title only as `WM_NAME`, which task bars read wrong beyond Latin-1, so the frame sets
`_NET_WM_NAME` too, in UTF-8, on every window it opens and whenever a title changes (`toolkit_x11_title`, EDITOR-82).

## 7. The single-file launcher starting a native program

On Windows a JVM app's code runs in a second run of the single file (`java.h`), so its windows are the pinned file's on
the taskbar. A native program's runs the same way (`program.h`): its app directory's launcher is the program built as a
Kotlin/Native shared library (`<name>.dll`, with Skia's DLL and its files beside it), which exports
`int toolkit_program_main(int argc, char **argv)` (UTF-8, without the program's name). The second run loads it, its
dependencies found beside it, and calls it with its own arguments. `programDirectory()` on Windows is the directory of
the loaded library that exports `toolkit_program_main`, so the program finds its files where it was unpacked, and of the
executable where none does. A plugin's library that asks is answered the same (EDITOR-177). The single file wears the
program's `.ico` (`--icon`, `singleFileTask(icon = ...)`), as a library carries no icon of its own. On Linux the launcher
already starts its directory's launcher as a program of its own, so a native program's executable is its launcher.
macOS packages a bundle, which the native program does not have yet.

## Order

1. `toolkit-libraries` (smallest; its native test loads the system's own C library and calls a function in it).
2. `toolkit-dialogs` (the frame's native dialogs moved, `openFiles` added; JVM consumers on `FilePath`).
3. `toolkit-crash` (C interface, native handler as a static library bound by cinterop, native tests: breadcrumbs kept in the mapped file,
   a crash on purpose in a child process reported, an ended run gathered).
4. `Outside.browse` and `open` natively; `isAltGraph` on compose-native's key events.
5. Published as one host minor version; dittoCODE takes it (OpenTrail natively, the theme import's dialog in common code).

## Recycle bin, file list on the clipboard, permissions (12-11)

Three gaps of dittoCODE's native program, closed in the host:

- `toolkit.shell.moveToTrash(FilePath): Boolean` (native targets): `gio trash` on Linux (the freedesktop.org Trash
  specification, as every file manager and the JVM's `Desktop.moveToTrash` do), `SHFileOperationW` with `FOF_ALLOWUNDO` on
  Windows, `NSFileManager.trashItemAtURL` on macOS. False leaves the file where it was; deleting for good is the caller's choice.
- `DesktopNativeClipboard.files()` and `setFiles(paths)` (compose-native 1.12.2-4): a file list as a file manager copies it.
  Windows `CF_HDROP` (a DROPFILES header and UTF-16 names); X11 `text/uri-list` and `x-special/gnome-copied-files`, offered
  from the clipboard's own window and asked of another program's. macOS has no compose-native window: the program reads
  and writes NSPasteboard's file URLs itself.
- `NativeFiles.writeWhole` on POSIX puts the permission bits of the file it replaces on the new one before the rename.


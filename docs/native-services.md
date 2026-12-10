# File dialogs, crash reports and native libraries in a native program (HOST-NATIVE-SERVICES)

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
  (default `SystemDialogs`) and `expect object SystemDialogs : FileDialogs`, the system's own. Every path is a
  `FilePath`. It needs Compose's runtime alone (published for every target), for the composition local.
- `jvmMain`: `SystemDialogs` is today's `NativeDialogs` (nativefiledialog-extended through LWJGL), moved here and renamed:
  the same dialogs, the same behaviour.
- `linuxX64Main`: xdg-desktop-portal's FileChooser over GLib's D-Bus client, moved from the frame's `PortalDialogs`
  (`parent` names the window, `x11:<id>`), with `multiple` for `openFiles`.
- `mingwX64Main`: the Common Item Dialogs, moved from the frame's `Win32Dialogs` (`owner` is the window), with
  `FOS_ALLOWMULTISELECT` and `GetResults` for `openFiles`.
- `macosArm64Main`: AppKit's `NSOpenPanel` and `NSSavePanel`, moved from the frame's `MacDialogs`.

`toolkit-ui` keeps what draws in the window (`FilePicker`, `FilesInWindow`, `WindowFileDialogs`) and takes
`toolkit-dialogs` as an `api` dependency; `FilePicker` answers in `FilePath`. The frame's `HostDialogs` for each target
asks `SystemDialogs`, so the program's dialogs and its modules' are one code. The browser keeps the frame's own
`BrowserDialogs` (asked in the page).

API change for JVM consumers (host minor version): `FileDialogs`' paths are `FilePath` (`path.filePath`, `filePath.path`
convert), `NativeDialogs` is `SystemDialogs`.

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
- Native: `crash.c` is compiled into the klib by cinterop with Kotlin/Native's clang for the target
  (`toolkit-crash/src/nativeInterop/cinterop/crash.def`, its source given to cinterop), and the program links it. No
  Zig, no JNI, no library file to find. With no JVM handler behind it, every crash signal on Linux and macOS (`SIGSEGV`,
  `SIGBUS`, `SIGILL`, `SIGFPE`, `SIGABRT`) is reported first and then passed on as before; on Windows the same unhandled
  exception filter and vectored handler as the JVM's. The run's directory, its lock and its breadcrumbs' file mapped into
  memory are the JVM's layout (`running/<pid>/session.lock`, `session.txt`, `context.bin`), so a launch gathers a native
  run that was killed outright as it does a JVM run's. An exception no code catches ends the program through
  Kotlin/Native's unhandled exception hook, which reports it first (`Crashes.exception`).
- Where reports go: `crashes/<app>` in the product's directory (`Product.home()`), or `TOOLKIT_CRASH_DIRECTORY` where set
  (tests); the JVM's as before. Nothing in AppData, nothing in the system's temporary directory.

Gathering natively takes what the run itself kept: its report where the handler wrote one, else its session and
breadcrumbs. The JVM's hs_err file and Windows Error Reporting's copy are JVM-side today; Windows Error Reporting for a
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

## Order

1. `toolkit-libraries` (smallest; its native test loads the system's own C library and calls a function in it).
2. `toolkit-dialogs` (the frame's native dialogs moved, `openFiles` added; JVM consumers on `FilePath`).
3. `toolkit-crash` (C interface, native handler through cinterop, native tests: breadcrumbs kept in the mapped file,
   a crash on purpose in a child process reported, an ended run gathered).
4. Published as one host minor version; dittoCODE takes it (OpenTrail natively, the theme import's dialog in common code).

# Host 0.63.0

It takes compose-lib 1.0.63 and compose-kmp 1.13.0-33. A program that uses none of what is new changes nothing.

## A native window's own picture on Windows

`OwnWindow.capture()`, `WindowBeside.capture()` and the picture F12 takes were Windows' copy of the window (PrintWindow), which on a private desktop
with an NVIDIA card once held what lay behind the window instead. Now the window draws a frame at once and that is read back, so the picture is right
whatever Windows holds: covered, off the screen (`visible = false`) or on a desktop nobody sees, and it shows the state as it is at the call. Programs
change nothing.

A child window that another runtime draws (an editor of the JVM's, `EmbeddedDocument`) is still taken from Windows' picture, but only where the rest of
that is what the window drew. Where it is not, its place shows what the window has under it.

For Compose without the host: `NativeWindow.capture()` of compose-kmp, on Linux and Windows, null while a window draws its frame.

## A native program on a Mac does what follows its window

`runWindow` and `runEditor` go on once the window closed, as on Windows and Linux: what a program does after `runWindow` now runs on a Mac too.
Until 0.62.0 the process ended inside it. So an update answered with "Now" opens the new version by itself there, with the same files (EDITOR-267).
The version that updates is the one that has to have this: a program released with an older host installs the update, and is then opened by hand once.

## Enter twice on "Now"

A second Enter while the update downloads does nothing. It chose "For next launch", so the program was updated and did not start anew.

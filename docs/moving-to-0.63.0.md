# Host 0.63.0

It takes compose-kmp 1.13.0-33. A program that uses none of what is new changes nothing.

## A native window's own picture on Windows

`OwnWindow.capture()`, `WindowBeside.capture()` and the picture F12 takes were Windows' copy of the window (PrintWindow), which on a private desktop
with an NVIDIA card once held what lay behind the window instead. Now the window draws a frame at once and that is read back, so the picture is right
whatever Windows holds: covered, off the screen (`visible = false`) or on a desktop nobody sees, and it shows the state as it is at the call. Programs
change nothing.

A child window that another runtime draws (an editor of the JVM's, `EmbeddedDocument`) is still taken from Windows' picture, but only where the rest of
that is what the window drew. Where it is not, its place shows what the window has under it.

For Compose without the host: `NativeWindow.capture()` of compose-kmp, on Linux and Windows, null while a window draws its frame.

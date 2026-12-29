# Host 0.56.0

It takes compose-kmp 1.13.0-28 with its skiko 0.156.1-5, and compose-lib 1.0.49. With them the numpad's digits reach a native Linux program as
`Key.NumPad0` to `NumPad9` while Num Lock is on, where they came as Home, End and so on.

A program needs no compose-lib entry of its own: the host brings it (`toolkit-widgets`). One that names a version keeps working, and then names
1.0.49 or later.

## Native windows without a graphics card

Where there is no OpenGL on Linux or Windows, or only an emulated one, the processor draws a native program's windows, and of each picture
only what changed since the last. A program changes nothing for it. With a graphics card, windows draw as before, and so do those of the JVM
and of a native program on macOS.

- **The drawing as it was before:** start the program with `SKIKO_RENDER_API=OPENGL` in its environment.
- **A Linux system without `libGL.so.1`** opens windows too.
- **A shared 3D view** (`SharedView`) asks for OpenGL itself, and from then on the windows of that process draw with it. Content of a program's
  own that needs the window's OpenGL calls `WindowGraphics.need()`. `WindowGraphics.context` is null in a frame that the processor draws, and
  `WindowGraphics.comes` says whether there will be one.
- **Content on Skia's own canvas** (`nativeCanvas`) counts as changed whole each time it draws. With `ChangingContent` and `Canvas.drawChanging`
  it says which part changed.
- **Pictures that a program paints itself, with no window,** are painted faster on Linux and Windows: Skia uses the processor's AVX2 or
  AVX-512 instructions, where it kept to SSE2 before.

## Shortcuts in the file picker

The window's own file picker follows Windows' `.lnk` shortcuts and a Mac's aliases: a shortcut to a directory opens it, and one to a file is
listed by that file's type and gives that file. A shortcut whose target is gone says so. A program changes nothing for it.

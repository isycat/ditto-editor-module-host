# Host 0.47.0

## New

- `SystemClipboard.picture()`: the picture on the clipboard as a PNG file's bytes, null where it holds none, on every desktop,
  native and JVM (EDITOR-140). A web page reads its own clipboard, as before. It asks the program that copied the picture,
  which may take a moment with a large one, so call it as the person pastes and not to find out whether there is one. A
  copied file that is a picture is in `SystemClipboard.files()`.
- Native Linux programs: a long text or file list that another program hands over in parts can be pasted. It was read as a few
  stray bytes or as nothing.

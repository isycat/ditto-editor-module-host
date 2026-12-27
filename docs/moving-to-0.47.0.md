# Host 0.47.0

## New

- `NamedThing(kind)`: a word for the sort of thing a panel shows, as "Maths" for a node, quiet at the right end of the panel's
  heading, before its buttons (EDITOR-149). A thing held beside it (`HeldThing`) has its own, shown while it is chosen. The word is
  given translated. `about` stays the heading's tooltip.
- `SystemClipboard.picture()`: the picture on the clipboard as a PNG file's bytes, null where it holds none, on every desktop,
  native and JVM (EDITOR-140). A web page reads its own clipboard, as before. It asks the program that copied the picture,
  which may take a moment with a large one, so call it as the person pastes and not to find out whether there is one. A
  copied file that is a picture is in `SystemClipboard.files()`.
- Native Linux programs: a long text or file list that another program hands over in parts can be pasted. It was read as a few
  stray bytes or as nothing.
- `Icons.Function`: the design's fx (EDITOR-150).
- `NamedThing` needs no icon: `NamedThing("Sparks")` is headed by its name alone (EDITOR-151). What makes one with an icon compiles
  and runs as before. `NamedThing.icon` may be null now, which only a program that reads it has to handle.

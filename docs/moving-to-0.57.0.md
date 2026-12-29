# Host 0.57.0

It takes compose-lib 1.0.50 and compose-kmp 1.13.0-29.

## Keys on selectable text

In a native Windows or Linux program a key pressed while selectable text had the keyboard, and a click on a link in a text, ended the program.
Now Ctrl+C and the Copy key copy what is selected, and other keys go on to the program. Native Mac programs still end at such a key.

## The key that renames

Headings of panels and sections, lists and trees of the design rename by the key the person has for Rename (`EditingCommands.RENAME`), and
their menus write that key; until now each heard F2 alone. In the host's windows a program changes nothing for it. A window that a program
makes itself, outside `EditorWindow`, provides `LocalRenameKey` with `rememberRenameKey(keymap)`.

## From one menu to the next

With a menu open, other menu buttons and dropdowns light up and open with one press. Every other press beside a menu, dropdown or popover
only closes it, on purpose. A program's own menu button does the same with `Modifier.opensMenu()` around it, pressed with `pressable`.

## One number for the host and all it brings

`com.isycat:ditto-versions` is a Gradle version catalog with every module of the host, compose-lib, Compose and Skia at the versions this
host was built and tested on. See the README, section 1, "One number for all of it".

Nothing has to change to take this host. A program that moves to the list:

- adds `versionCatalogs { create("host") { from("com.isycat:ditto-versions:0.57.0") } }` to its `settings.gradle.kts`;
- names `host.editor.module.frame`, `host.compose.lib.ditto` and so on in its build scripts;
- takes its own lines for the host, compose-lib, Compose's own build and Skia out of its catalog.

From then on one number changes with a new host. A program can still give one thing another version, `version("compose-lib", "…")` after
`from(…)`.

## The feedback card in more languages

The host has the feedback card's words in German, Swedish, Simplified and Traditional Chinese, Japanese and Korean, on every target. They
stand behind what a program adds with `Languages.add` in one of these languages, and also in one of their countries' (`de-AT`, `zh-TW`), so a
program changes nothing and needs no translation of the card. Its own translation of the same text still comes first. A program that offers
none of these languages offers no more than before. The host's other words are not translated yet, except the names of keys in German on the JVM.

## A press held still lists what overlaps

`HeldPress` keeps the list, `Modifier.heldPress` hears the press and stands after the view's own gestures, and `HeldList` draws the list in the
same box as the view. A program gives what lies under the pointer, each an `UnderPress`. A view that hears its presses itself calls `open`,
`letGo` and `close` on it. `NodeGraph` does it by itself.

## A document's notices are its own

A notice told with `from` (`DocumentContext.tell`) shows while that document is in front, is back as its tab is chosen again, and goes as the
document closes; each document keeps its last one. One of work under way (`Notice.progress`) stays over the window's other tabs, with what
came of it, until it is put away. Without `from` nothing has changed. A program that put its notices away by hand as another tab came to the
front can leave that out.

## A window with nothing open yet

- Native: `Modifier.routesKeys(bar)` around all the window holds, in place of `onPreviewKeyEvent { bar.key(it) }`, which heard no key while
  nothing had the keyboard, as after a dialog was cancelled.
- The JVM: a program whose first window opens under 600 wide (`AppWindow(ownTitleBar = true)`) has the narrow title bar and sizes there too.

## Tab

Held down, Tab hides or shows the floating panels once, not at each repeat, and a press that began in a field leaves them alone. In a one-line
field with symbols it goes on to the next control. A program's own way round either can go.

## Symbols are picked at the field

A `Field` or `TextArea` given `FieldCaret(SymbolPicks(…))` has a smiley at its end that opens its symbols in a small popup at the field, as an
emoji picker does. The keyboard stays in the text.

## A bar whose last groups stay

`ActionBar(groups, last, place)` keeps the `last` groups out while the others go under More in a narrow view, for what a person came to do there.

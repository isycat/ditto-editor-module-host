# Host 0.59.0

It takes compose-lib 1.0.60 and compose-kmp 1.13.0-32.

## The Keyboard page of Preferences

- `KeyDeclaration(heading = "Sketch")` puts a module's key under a heading of its own on the page and in the list beside it, with the program's commands
  of the same heading. Without one, all of a module's keys stand under the module's name, as before.
- Two keys of one name under one heading say under it where each acts, "In a sketch", where nothing says what they do (`explains` is empty). A program
  changes nothing for that, but `explains` tells more: what the key does, in one line.
- Where a key may act in several places it keeps a button for each, now in the same order on every row.

## The list of sections in Preferences

A section pressed in the list stays the one lit, also where the page ends before it can reach the top, until the page is scrolled. Nothing to change.

## An open sketch, drawn as dittoCAD draws it

`sketchCurve`, `sketchPoint`, `sketchRegion` and the other `sketch…` functions, `SketchMarks` for the constraints' signs and `SketchSizes` for the dimensions
(compose-lib's ditto parts) draw a sketch in the view's own pixels. They know no camera, solver or document. A program that draws an open sketch takes them in
place of its own drawing.

## Snap layouts over the maximise button

On Windows 11 a native window with the program's own title bar shows the system's snap layouts while the pointer rests on its maximise button. Nothing to
change where the bar is given `rememberTitleWindow`, as the host's own bars are.

## Keys as keycaps in more places

Status lines, notices, dialogs and start pages draw the keys they name as keycaps, as menus and tooltips do since 0.58.0. A program names them where the
part can't know them: `Fact(keys = ...)` for a line of facts, `SuggestionList(footKeys = ...)` for the line under a list of suggestions.

## Tooltips

Of a tooltip inside another only the innermost opens. On the JVM `widgetPlatform.Tip` stands by the pointer position it is given, no longer by the system's
pointer. Nothing to change.

## Shift, Ctrl, Command and Alt in native programs

They work in the list of a held press (`HeldPress`), on headings (Alt folds all), in the anchor picker and in item lists, as they did on the JVM. A native
window on Linux and Windows now says which are held (`LocalWindowInfo.keyboardModifiers`); Compose's own windows on macOS and its page in a browser still
don't, so a program's own code reads them from the pointer's or key's event. Nothing to change.

## Signed updates from GitHub

A program that names its public GitHub repository and its releases' key now asks at its start whether to update: Now, For next launch, or Not today.

```kotlin
EditorProgram(…, updates = UpdaterConfig("isycat/dittoCODE", publicKey = "<128 hex digits>"))
```

A program that names none has nothing to change. It works for a program that ships as one file on Windows and Linux and as a bundle on macOS, on the
JVM and natively, from a public repository alone. Each release is signed with `signReleaseTask`, whose key is a secret of the repository.
[updates.md](updates.md) has the steps.

The machine behind it is a module of its own, `com.isycat:toolkit-updates`, without an interface: a program that isn't on the host uses its `Updater`.

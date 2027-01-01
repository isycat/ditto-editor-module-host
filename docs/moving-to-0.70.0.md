# Host 0.70.0

It takes compose-lib 1.0.71. Programs have nothing to change, but for one line in ditto3D's trees (below). It brings the module for git and GitHub.

## In every panel

- A list that scrolls itself (`Tree`, `ReorderList`, `TabularList`, `Table`) keeps as much room under its last row in a floating panel as it
  has at its sides, so the light on that row no longer runs into the panel's round corners. A program that gave such a list room there takes
  it out: ditto3D's `bottom = TREE_SIDE` in `SceneHierarchyContent.kt` and `Ditto3dSkeletonPanel.kt`.
- The unfolded items of an `ItemList` share one column of names, so their values line up from one item to the next.

## Updates

- An update waits only for the new version's answer in its trial start, no longer for that start to end. The question names each step, and the
  log says what each took. `toolkit.updates` has `UpdateStep` and a second `Update.install` for programs without the host's question.
- Linux and macOS: what a JVM inside a native program starts for the person, as the new version after "Now", outlives the program.

Both help the updates made from a version built on this host.

## Git and GitHub in a program

`ditto-components-github` is the git panel, its dialogs and the sign-in to GitHub, for a program that names it
([github-module.md](github-module.md)); `ditto-components-github-engine` is the same without an interface. No other program gets anything of them.
Who is signed in is kept by the system's own credential store.

Not tried yet: GitHub itself, signing in in a real browser page, and the credential stores and the sign-in's way back on Windows and macOS.
A fix of these two modules can come alone, as 0.70.1.

`Web.send` (`toolkit-shell`) sends any method, headers and body; in a page it gives null. On native Linux `Web.post` names itself `toolkit`, as
`Web.get` does.

## Gone from compose-lib

The embedded browser and text to speech, which no current program uses. A program that lists the repository jogamp.org for them alone can
drop that line.

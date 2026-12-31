# Host 0.70.0

Programs have nothing to change, but for one line in ditto3D's trees (below).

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

## The GitHub module's place

`ditto-components-github` and `ditto-components-github-engine` ([github-module.md](github-module.md)) hold no code yet, and are not
published until they do.

## Gone from compose-lib

The embedded browser and text to speech, which no current program uses. A program that lists the repository jogamp.org for them alone can
drop that line.

# Host 0.50.0

## Panels over a view are sized by their edges, and stay so (EDITOR-ALIGN-39, the compose-lib after 1.0.16)

- The free side edge and the bottom edge of every panel in a `PanelArea` are taken on their line, 6 outside it or 4 within, with the
  system's resize arrows on Windows and Linux. A panel dragged taller than what it holds is drawn that tall. A double press on an edge
  undoes it. Those 6 beside and under a panel are the edge's: a press or the wheel there doesn't reach the view.
- The host keeps where the panels stand, their sizes and folds in the program's preferences, one entry for each `EditorDocument.editor`
  (`panel-places.<editor>`). A program changes nothing.
- `PanelPlaces(saved = …)` with the same text at every start is a program's own first layout, and what the host kept goes over it. A
  program that hands back what it kept itself still has its own, and can take that out. New `PanelPlaces` given to a `PanelArea` that
  is shown already, as "Reset layout" does, set the panels back for good.
- A window without the host's frame gives `LocalPanelsKept` a `PanelsKept` of its own to have them kept.
- `OverPanelColumn` and `OverPanelsFloating` only lay panels out, as before: a program on them wires its own edges.

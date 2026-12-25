# Host 0.44.0

## Changed

- A notice stands in the middle of what the panels leave free, never over a panel, and no wider than that space.
- Escape closes Preferences and brings back the document that was in front before. What is typed in a search, a field, an
  open list and keys being recorded take Escape first. Every setting changed stays changed.
- Java programs: a menu, list or tooltip shows in the frame that opens it, also where that frame starts an animation, as
  a pressed button's fading does, or comes from the title bar. A part that measures itself and then changes, as a toolbar
  folding a label away, is right in its first picture. Until now both took one frame more.
- Headings keep their wide letters when a program reads the design's fonts more than once (`useDittoFonts`).
- Native Windows programs no longer hang for good just after they start (about 1 start in 1,000). The host starts Kotlin's
  finalizer thread before `main`; a program that did so itself can leave that out.
- Windows programs no longer stand still for good while a report is written, after a crash or where the interface did not
  answer for two seconds. A report has no minidump any more, only every thread's stack, the breadcrumbs and the modules.
  `CrashReport.MINIDUMP` is gone: a program that read or named that file takes the line out. Also in 0.41.1.

# Host 0.68.0

There is nothing a program has to change. It takes compose-lib 1.0.69 and compose-kmp 1.13.0-35.

## A document the program saved itself

A program that saves a document past the host's Save, as a project of many files, says so with `DocumentContext.saved(document)`
once it has gone well. The copy kept against a crash goes at once, and work opened again after a crash counts as unsaved no more.

## The work of a run that is still ending

`DocumentRecovery.leftBy(run)` gives the work one run kept, named by its `Runs.own` (`systemRuns.own`), though its process may
still be ending, which `left()` leaves out. For a program that starts itself again after a failure: it `claim`s what it opened
again, so that it isn't offered too.

## A smaller download

`-PsingleFileLevel=19` on a release's build packs a `singleFileTask` program smallest (docs/single-file.md). A build without it is
packed as before.

## Fixed

- Linux, native: a window no longer stops for good when some 65,000 pieces of work are queued at once for the main thread.
- Linux: the launcher's start picture goes also where the program's path is long and `XDG_RUNTIME_DIR` isn't set.
- Linux: a single file under another name than its program's (`sample (1)`) is updated itself, and opens the files it is made the
  opener of. No program unpacked from a single file is ever updated in place of it.
- Windows: the files a single-file program opens show its document icon, where it carries one (`<program>-doc.ico`,
  `<product>-doc.ico` or `document-icon.ico` beside its launcher in the app directory). It is kept in `~/.ditto/icons`. Where
  the person made the program the opener of its files before, the icon changes at the next start, and nothing is asked again.
- Web: a closed document is freed once a key was pressed in one of its text fields. The page's typing and the panels' Tab each
  kept the last key's element, and with it the document.

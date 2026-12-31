# Host 0.68.0

There is nothing a program has to change.

## A document the program saved itself

A program that saves a document past the host's Save, as a project of many files, says so with `DocumentContext.saved(document)`
once it has gone well. The copy kept against a crash goes at once, and work opened again after a crash counts as unsaved no more.

## The work of a run that is still ending

`DocumentRecovery.leftBy(run)` gives the work one run kept, named by its `Runs.own` (`systemRuns.own`), though its process may
still be ending, which `left()` leaves out. For a program that starts itself again after a failure: it `claim`s what it opened
again, so that it isn't offered too.

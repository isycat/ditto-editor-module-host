# Host 0.63.0

## A native program on a Mac does what follows its window

`runWindow` and `runEditor` go on once the window closed, as on Windows and Linux: what a program does after `runWindow` now runs on a Mac too.
Until 0.62.0 the process ended inside it. So an update answered with "Now" opens the new version by itself there, with the same files (EDITOR-267).
The version that updates is the one that has to have this: a program released with an older host installs the update, and is then opened by hand once.

## Enter twice on "Now"

A second Enter while the update downloads does nothing. It chose "For next launch", so the program was updated and did not start anew.

# Host 0.71.0

There is nothing a program has to change. It takes compose-kmp 1.13.0-36; compose-lib stays at 1.0.71.

## Windows that stop drawing

- Native programs: a frame asked for on another thread than the main one (a part calling `invalidateDraw()` there, as when its picture is
  ready) could be lost, and the window then never drew again. It no longer is. Waiting for a frame (`withFrameNanos`) on another thread was
  always safe.
- Windows, Java and native: no wait for the system's compositor (`DwmFlush`) is without end. Where it does not answer, the frames go by time
  until it does. This is a precaution: no program was seen to hang there.

## Exports

A cancelled export, or one whose program ended, leaves no `.job-*` directory behind for a read-only file in it. Windows with Java 25 kept
those; earlier Java versions did not. Directories left by older versions go at the next export to the same place.

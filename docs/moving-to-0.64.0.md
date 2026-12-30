# Host 0.64.0

It takes compose-lib 1.0.63 and compose-kmp 1.13.0-33, and follows 0.62.0: there is no 0.63.0. A program without updates of its own changes nothing.

## The updater knows its keys

`UpdaterConfig` and `signReleaseTask` need no key any more. Take `publicKey = …` out of both, and whatever kept it:

```kotlin
UpdaterConfig("isycat/dittoCODE")
signReleaseTask("signRelease", program = "ide", version = …, files = …)
```

isycat's two public keys are in toolkit-updates (`ReleaseKeys`): the key in use, and the next one, which is kept apart until it is needed. A key can so be
rotated, or burned once it is stolen, by a new host version, and every copy goes on updating by itself ([updates.md](updates.md#changing-a-key)). The
repository's secret `RELEASE_KEY` stays as it is.

Make a program's first release with updates on this version or a later one: a copy made with an older host knows one key alone, and can never be given another.

A copy whose keys are all too old for the newest release takes an older one that knows the later keys, and comes to the newest from there.

## A native window's own picture on Windows

`OwnWindow.capture()`, `WindowBeside.capture()` and the picture F12 takes were Windows' copy of the window (PrintWindow), which on a private desktop
with an NVIDIA card once held what lay behind the window instead. Now the window draws a frame at once and that is read back, so the picture is right
whatever Windows holds: covered, off the screen (`visible = false`) or on a desktop nobody sees, and it shows the state as it is at the call. Programs
change nothing.

A child window that another runtime draws (an editor of the JVM's, `EmbeddedDocument`) is still taken from Windows' picture, but only where the rest of
that is what the window drew. Where it is not, its place shows what the window has under it.

For Compose without the host: `NativeWindow.capture()` of compose-kmp, on Linux and Windows, null while a window draws its frame.

## A native program on a Mac does what follows its window

`runWindow` and `runEditor` go on once the window closed, as on Windows and Linux: what a program does after `runWindow` now runs on a Mac too.
Until 0.62.0 the process ended inside it. So an update answered with "Now" opens the new version by itself there, with the same files (EDITOR-267).
The version that updates is the one that has to have this: a program released with an older host installs the update, and is then opened by hand once.

## Enter twice on "Now"

A second Enter while the update downloads does nothing. It chose "For next launch", so the program was updated and did not start anew.

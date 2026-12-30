# Host 0.65.0

It takes compose-lib 1.0.64 and compose-kmp 1.13.0-33.

## An opening card laid out as About

`SplashArt(layout = SplashLayout.Titled)` has the icon over the program's name and the icon again, large and faint, behind them. `SplashWord(bold = true)` sets
a word of the name bold, as About has it. The other layouts look as they did.

## Nothing of the host's in AppData

On Windows the host kept Explorer's thumbnailer in `%LOCALAPPDATA%\ditto\shell` and the previews it shows in `%LOCALAPPDATA%\ditto\thumbnails`. Both are in
the person's home now, in one directory that every program shares: `%USERPROFILE%\.ditto\shell` and `%USERPROFILE%\.ditto\thumbnails`
(`WindowsThumbnailer`). `ThumbnailCache`, `installWindowsThumbnailerDll` and the thumbnailer itself agree on it. A program that uses them changes nothing.

- The previews keep within 64 MB: past it, the oldest go. On macOS and Linux too, where they stay in the system's cache directory.
- A program started from its launcher moves out what an earlier host left, whatever the person answered to the offer to open files, and asks nothing
  again: it registers the thumbnailer in its new place, then removes the old one and the old previews. Only files the host itself named go. A library
  Explorer still has loaded goes at a later start.
- Programs with different versions of the host share the thumbnailer: none replaces a newer one, and one that a program keeps in its own directory stays
  registered while it is there and no older.
- While a program with an older host is still in use, it puts its own thumbnailer back in AppData as it starts, and the next start of a newer one moves it out again.

A program that registers the thumbnailer itself, as a native one does, takes the place from the host in place of a path of its own:

```kotlin
val registered: String? = …   // the default value of HKCU\Software\Classes\ + WindowsThumbnailer.KEY
val library = WindowsThumbnailer.install(bytes, registered)   // where Windows is to load it from
WindowsThumbnailer.leaveAppData(localAppData, registered, bytes) { place -> /* write it to that value */ }
```

`FileTypesOffer.look()` does the second by itself where the program has `toolkit-thumbnailer.dll` beside it.

## Temporary files

Windows' directory for temporary files is in AppData as well. A packed program already had its own; now so does every other run on Windows that has named its product:

- `Disk.temporaryDirectory` is in `~/.<product>/temp`, a native program's too, as the updater's trial start is. What a run left there goes after a month.
- `Install.cache` of a run from no install (from Gradle or an IDE) is `~/.<product>/cache`.
- `Packaging.NATIVE_OPTIONS` turns the JVM's performance data off (`hsperfdata`), which it writes to AppData whatever its options say.

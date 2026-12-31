# An app as one program

`singleFileTask` (ditto-build-logic) writes an app's directory as one program for Windows or Linux
(`toolkit.packaging.SingleFile`, `toolkit-single-native`). Its first run unpacks the directory, and every run starts the
app from there.

## Where it unpacks

By default into `apps` beside the program. Given `home = ".acme"`, into `~/.acme/apps` in the person's home
(`%USERPROFILE%\.acme\apps` on Windows), wherever the program is. It is for a program people keep on a desktop that is
synced, or download again and again: the program's directory then holds the program alone, and all its copies share one
unpacked version. The application data directories are never used.

`<product>.apps`, the JVM's temporary directory, crash logs and heap dumps, and `Install.cache` follow, and so do the
app's companions. Where the person has no home that can be written in, or its path has characters Windows' code page
cannot pass to Java, the program unpacks beside itself as before.

`SingleFile.defaultHome` is the one place that decides for a program that says nothing.

## How small it is

Its files are compressed with zstd at level 9, which takes seconds. `-PsingleFileLevel=19` on the build that makes a release
packs them smallest: some twenty times as long to pack, about a tenth off a large program, and it unpacks at about the same speed.

## What it removes, with a home

- At a start: the app's other versions no run uses, and what a stopped unpack left.
- At an app's end: its `.running` marker, `launches/<name>` and `temp/<name>` where they are empty, and the lock, unless
  another run is there. What a run whose launcher was killed left goes with the next one.
- `launches/<name>` keeps what the last five bad ends left.
- At a start, in `apps` beside the program: what an earlier launcher of the app left there (versions marked `.unpacked`,
  the lock, the card's times, records), once no run uses it, then `apps` where it is empty. The app's own files there (`cache`,
  `crashes`, a `temp` with files in it) stay: an app that wants them moved moves them itself.

Only names a launcher writes are removed, never through a link, and never a version whose marker a run holds. An
update started while the old version runs leaves that version until a start after it has ended.

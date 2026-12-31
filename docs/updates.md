# Updates

A program gets its new versions from its own GitHub releases, signed. The machine for it is a module of its own,
`com.isycat:toolkit-updates`, for any program, however small. It has no interface: what a program does about a new version is its own. A program
on the editor host gets a question with it, for nothing ([below](#on-the-host)).

## In any program

```kotlin
val updater = Updater(UpdaterConfig("isycat/emoshi"), program = "emoshi", version = "1.0.0")

fun main() {
    updater.start()                      // first thing
    …
    val update = updater.check()         // null: nothing newer
    if (update?.install() == true) {     // downloaded, checked, in place: the next start is the new version
        updater.restart()                // or now
    }
}
```

- `start()` comes before any window and before anything of the person's is read. Mostly it does nothing. The version before runs the new one once to
  see whether it starts, and that run ends here. After a `restart()` it waits until the program that asked for it is gone, so what only one run may
  hold (a mutex, a lock) is free: take that after it.
- `check()` and `install()` suspend, and wait off the caller's thread. `install` tells how far the download is. Where it answers false, `update.problem`
  says why (`OFFLINE`, `DAMAGED`, `DOES_NOT_START`, `NOT_IN_PLACE`), and the program that runs stays as it was.
- `restart()` ends the run at once, so what is to be saved is saved before. A program that ends in its own way calls `startAnew()` last instead.
- A version just put in place is known to run once it has for ten seconds. A program that is done sooner calls `runsWell()`.
- Nothing is thrown, and `log = { … }` hears what was done and why something was not. Common code calls all of it anywhere: on a phone, in a
  browser and in a run from the build there is never anything newer.

## On the host

```kotlin
EditorProgram(
    "ide", "dittoCODE",
    about = ProgramAbout("", version = "1.3.0"),
    updates = UpdaterConfig("isycat/dittoCODE"),
)
```

`runEditor` does the rest, for JVM and native programs alike. As the program starts it looks for a newer version and asks:

| Answer | What happens |
|---|---|
| **Now** (Enter) | The download shows how far it is. The program then closes as Quit does, asking about unsaved work, and starts anew with the same files open. |
| **For next launch** | The new version comes in while the person works, unseen. The next start is the new version. |
| **Not today** (Escape) | Nothing, and no question until the date changes where the person is. |

### In a browser

A page never updates itself. A program that names its `updates` there too offers its desktop app instead, on the first visit, as a notice: "We strongly
recommend the native dittoCODE app for Windows. Get it?" It is shown to people on Windows, macOS and Linux, never on a phone or tablet, nor in a page shown within another.

| Answer | What happens |
|---|---|
| **No thx, boomer 💅** | It is never asked again in this browser. |
| **maybe later** | It is asked again after a week. |
| **yes!** | The repository's newest release opens in a new tab, and it is never asked again. |

## What is read

- **The repository is a public one.** Releases are read without signing in, and no program ever carries a token. For a private repository the
  program finds nothing and asks nothing.
- **The release's tag tells its version:** `ReleaseFormat(tag = "release-{version}")`, or `"v{version}"`, or `"editor-{version}"` where a repository
  releases more than one thing. Versions are numbers with dots between. The highest is taken, whichever came last, and drafts and pre-releases are
  passed over (`prereleases = true` takes those).
- **The running version** is the one given to `Updater`, on the host the About's, or `UpdaterConfig.version` where that names one. A version that is no number, as a build from source has, is never updated.

## What it runs on

| Program | Updated |
|---|---|
| Windows and Linux, one file made with `singleFileTask`, JVM or native | Yes, under the name it has |
| A native program that is one file by itself, on any of the three | Yes, under the name it has |
| macOS, a bundle (`.app`), JVM or native | Yes, in the directory it is in |
| An installed package (`.msi`, `.deb`, `.rpm`), a directory of files (a native program with DLLs beside it), a JVM run from the build | No |
| A place the person can't write to (`Program Files`, a Mac app still in its download's quarantine) | No |

Where it can't, `check()` finds nothing, and the log says why. A browser page and a phone's app have no updates of their own.

A native Compose program for Windows has Skia's DLL beside it, so it can only be updated as one file made of the two. The launcher in that file runs the
program as a library, not as an `.exe`, which takes three things:

1. In the build, beside the executable: `mingwX64().binaries.sharedLib { baseName = "emoshi" }`.
2. In `mingwX64Main`, the function the launcher calls:

   ```kotlin
   @OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
   @CName("toolkit_program_main")
   fun programMain(count: Int, arguments: CPointer<CPointerVar<ByteVar>>?): Int {
       main(Array(count) { arguments?.get(it)?.toKString().orEmpty() })   // or main(), where it takes none
       return 0
   }
   ```

3. The packaging tool, over the directory with `emoshi.dll`, Skia's DLL and `icudtl.dat` (`linkReleaseSharedMingwX64` puts all three in one):
   `java -cp <com.isycat:toolkit-package and what it needs> toolkit.packaging.Cli single-file <directory> <emoshi.exe> --launcher emoshi.dll
   --product emoshi --system windows-x86_64 --icon <emoshi.ico>`.

A single file with an `.exe` as its launcher does not start: that is how a Java program's directory looks.

## What it is safe against

- **A file from someone else.** Each file's SHA-256, size, name, system, version and program are signed with ECDSA on P-256. The program checks
  that against the keys it carries before it downloads anything, and the file against that before it runs or unpacks it. An older or the same
  version is never taken.
- **A new version that does not start.** It is run once, unseen, before it takes the program's place, and has to say which program and version it
  is. One that fails is not offered again. Only its answer is waited for, five minutes at most, never what else that run does or starts. The
  question says so while it lasts, and the program's log has what each step took (`install`'s `step` tells a program without the host).
- **One that starts and never gets going.** The version before is kept beside the program until the new one has run ten seconds or ended well.
  After three starts without either, the one before is put back.
- **A download cut off, a full disk, two copies running.** The program's file is only ever replaced by a whole, checked one, by renaming. Each copy
  downloads under a name of its own.

## Signing a release

1. **Have the key in the repository.** isycat's is one for all programs, as a signature names its program: create the secret `RELEASE_KEY` in the repository
   once, with any value, and repo.isycat.com's weekly sync puts the key in. Whoever has the key can sign versions that every copy accepts, so it is in
   stores for secrets alone, never in a file. Its public half is in the updater.
2. **Add the task** to the program's build:

   ```kotlin
   signReleaseTask(
       "signRelease", program = "ide", version = provider { version.toString() },
       files = layout.dir(providers.gradleProperty("release.dir").map(::File)),
   )
   ```

3. **Sign what was built,** in the release's workflow, with a directory for each system and its one file in it: `windows-x64/`, `linux-x64/`,
   `macos-arm64/`. A Mac's bundle goes in as a zip, made with `ditto -c -k --keepParent dittoCODE.app dittoCODE-mac.zip`. The task writes
   `update.json` beside them, and all of it is uploaded to the release:

   ```yaml
   - run: ./gradlew signRelease -Prelease.dir="$PWD/release"
     env: { RELEASE_KEY: "${{ secrets.RELEASE_KEY }}" }
   - run: gh release create "release-$VERSION" release/update.json release/*/*
     env: { GH_TOKEN: "${{ github.token }}" }
   ```

   `gh release create` makes the release public only once every file is there. Two systems' files need two names.

Keep the secret in an environment that only release tags may use.

## Changing a key

A copy of a program takes what is signed with a key it carries, and nothing else can tell it of another. So the updater has two public keys built in
(`ReleaseKeys`), and a program names none: that of
the **key in use**, which its repository signs with, and that of the **next key**, whose private half lies where no workflow can read it. What
changes a key is always the same: the next key signs from now on, and a new one takes its place.

1. The next key becomes the repository's `RELEASE_KEY`, and a new next key is made.
2. `ReleaseKeys.kt` in toolkit-updates gets the two of them, without the old key, and the host is released. A program has them once it takes that version.
3. The next release is signed with the new key in use. Every copy knows it already, takes the release, and knows the new next key from then on.

For isycat's programs, `infra/release-key.sh` in repo.isycat.com does the first and prints the lines of the second.

- **To rotate**, nobody is in a hurry: do the second step whenever the program is next released.
- **To burn** a key that may be in someone else's hands, release each program at once. Whoever has the key can only harm a copy that still carries it,
  and only by putting a release in the program's own repository, which is all that a program reads. So close that way too. A copy is safe
  once it has updated, and nothing can reach one that has not.
- **If the next key is lost or stolen**, a new one takes its place the same way, and the key in use signs on.
- **If both are**, each program is released with two new keys, and everyone installs that version by hand.

**A copy that missed a change** knows neither key of the newest release. It takes the last release signed with a key it does know, and that version knows the later
ones, so it comes to the newest in steps. So leave old releases where they are. Up to host 0.62.0 a program carries one key and takes no steps.

A program that isn't isycat's names two keys of its own, as `publicKeys` in `UpdaterConfig` and in `signReleaseTask`.

## A program on the host without `runEditor`

It makes its `Updater` and calls `start(arguments, settles = null)` as the first thing it does. Where `canUpdate`, it gives
`HostDocuments.updates` an `Updates(updater, version, preferences)` for the frame's question (or shows `UpdatePrompt` in a window of its own). It calls
`Updates.started()` as it ends well, and last `Updates.startsAnew(files)` where `HostDocuments.startsAnewWith` names files.

`.github/scripts/updates.py` updates a packaged notes program from one version to the next on the system it runs on.

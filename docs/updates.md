# Updates

A program on the host gets its new versions from its GitHub releases, signed, once it says where they are:

```kotlin
EditorProgram(
    "ide", "dittoCODE",
    about = ProgramAbout("", version = "1.3.0"),
    updates = UpdaterConfig("isycat/dittoCODE", publicKey = "<128 hex digits>"),
)
```

`runEditor` does the rest, for JVM and native programs alike. As the program starts it looks for a newer version and asks:

| Answer | What happens |
|---|---|
| **Now** (Enter) | The download shows how far it is. The program then closes as Quit does, asking about unsaved work, and starts anew with the same files open. |
| **For next launch** | The new version comes in while the person works, unseen. The next start is the new version. |
| **Not today** (Escape) | Nothing, and no question until the date changes where the person is. |

## What is read

- **The repository is a public one.** Releases are read without signing in, and no program ever carries a token. For a private repository the
  program finds nothing and asks nothing.
- **The release's tag tells its version:** `ReleaseFormat(tag = "release-{version}")`, or `"v{version}"`, or `"editor-{version}"` where a repository
  releases more than one thing. Versions are numbers with dots between. The highest is taken, whichever came last, and drafts and pre-releases are
  passed over (`prereleases = true` takes those).
- **The running version** is the About's, or `UpdaterConfig.version`. A version that is no number, as a build from source has, is never updated.

## What it runs on

| Program | Updated |
|---|---|
| Windows and Linux, one file (`singleFileTask`), JVM or native | Yes, under the name it was released as |
| macOS, a bundle (`.app`), JVM or native | Yes, in the directory it is in |
| An installed package (`.msi`, `.deb`, `.rpm`), a directory of files, a run from the build | No |
| A place the person can't write to (`Program Files`, a Mac app still in its download's quarantine) | No |

Where it can't, nothing is asked, and the run's log says why. A browser page and a phone's app have no updates of their own.

## What it is safe against

- **A file from someone else.** Each file's SHA-256, size, name, system, version and program are signed with ECDSA on P-256. The program checks
  that against the key it carries before it downloads anything, and the file against that before it runs or unpacks it. An older or the same
  version is never taken.
- **A new version that does not start.** It is run once, unseen, before it takes the program's place, and has to say which program and version it
  is. One that fails is not offered again.
- **One that starts and never gets going.** The version before is kept beside the program until the new one has run ten seconds or ended well.
  After three starts without either, the one before is put back.
- **A download cut off, a full disk, two copies running.** The program's file is only ever replaced by a whole, checked one, by renaming. Each copy
  downloads under a name of its own.

## Signing a release

1. **Make a key, once.** It is one line, and whoever has it can sign versions that every copy of the program accepts. It belongs in the system's
   credential store and in the repository's secrets, never in a file. dittoSPACE's `companion/scripts/release-key.ps1 -Create` makes one of the same
   form and keeps it in Windows' Credential Manager; `-PublicKey` prints the half that goes in `UpdaterConfig`, and `-ToClipboard` copies the key for
   the secret. A signature names its program, so one key can serve several.
2. **Add the task** to the program's build:

   ```kotlin
   signReleaseTask(
       "signRelease", program = "ide", version = provider { version.toString() }, publicKey = "<the same 128 hex digits>",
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

Keep the secret in an environment that only release tags may use, and lose no copy: with the key gone, everyone installs the next version by hand.

## A program without `runEditor`

It calls the same parts: `UpdateStart.answerTrial(id, version)` as the first thing it does, `Updates.of(...)` and `UpdateStart.goesBack` before its
window, `HostDocuments.updates` for the frame's question (or `UpdatePrompt` in a window of its own), `Updates.started()` as it ends well, and last
`Updates.startsAnew(files)` where `HostDocuments.startsAnewWith` names files.

`.github/scripts/updates.py` updates a packaged notes program from one version to the next on the system it runs on.

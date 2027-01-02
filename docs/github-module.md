# The GitHub modules

Two modules for programs that keep a project in git or on GitHub. A program takes them only by naming them: nothing of the host
stands on them, so the others carry none of it.

- `ditto-components-github-engine`: the engine. No interface, and no word of any program.
- `ditto-components-github`: the panel and its dialogs, on the host's look. It brings `ditto-components-github-engine`.

They are built for the JVM, the browser and native Windows, Linux and macOS, and have the host's version.

## Taking them

Name the module. No version, no repository and no plugin beside what a program on the host has already:

```kotlin
implementation("com.isycat:ditto-components-github")
```

The host gives the version (`toolkit-widgets` carries it, as it does compose-lib's). With the host's list of versions (README,
"One number for all of it") it is `implementation(host.ditto.components.github)`, and only the list also brings a fix published alone: it
is the one number a program raises.

A program on the list needn't watch the host's package as well for new versions: `com.isycat:ditto-versions` is published with
every host version and with every fix alone, once each time.

## Using them

Three things: GitHub and git as the system or page has them, a `GitProgram` that says what the program is, and three places in
the interface.

```kotlin
// A computer. In a page: browserGitHub(signIn, named = "one-program"), and no git of its own.
val gitHub = desktopGitHub(signIn, kept = directory, named = "One GitHub", schema = "one.github.signin", browse = ::openInBrowser)
val git = GitController(program, LocalGit(), gitHub)
```

- **`signIn`** is the address of the program's own sign-in endpoint, ending in `/`. Without one, pass no `gitHub`: git on this computer
  works alone, and nothing of GitHub is shown. Nothing of it is shown either while the address does not answer.
- **The names are for good.** `kept`, `named` and `schema` say where the working copies and the sign-in are. A program that changes one has
  signed everybody out and lost what they had not committed. The sign-in itself goes to the system's credential store, never to a file.
- **A page** also serves `github-return.html` beside itself, which GitHub's window comes back to. Beside words of its own it has this script, with `named` as its channel:

  ```html
  <script>
  // Hands GitHub's answer to the app's page, on a channel pages of this domain alone hear, and clears it from the address.
  // The app then closes this window.
  const back = Object.fromEntries(new URLSearchParams(location.search));
  history.replaceState(null, '', location.pathname);
  const app = new BroadcastChannel('one-program');
  app.onmessage = ({ data }) => { if (data === 'close') window.close(); };
  app.postMessage(JSON.stringify(back));
  </script>
  ```

**What the program says** is `GitProgram`, all of it called on the interface's thread and read as state:

- `name`, its `documents` and the one in `front`. A `GitDocument` has a title, whether it is unsaved, its `place`, and the place of its
  project's own file (`project`), null for a file by itself, which has no git panel.
- `save`, `reload` (git changed the files under it), `open`, `saveAt`, `letGo`, `canSave`, `fileName`, and `tell` for what went well.
- What a file of its projects is: `itemOf` names it and gives it an icon, `changes` says what differs between two versions of it in the
  program's own terms, and `select` picks it in the view. A `GitItem` with `told = false` is a file it can say nothing of, whose row does not unfold. `projectFile`, `projectsIn` and `projectTitle` find its projects in a repository.

A place on GitHub is `github://owner/repository/path` (`GitHubPlace`). The program reads and writes the files there through
`gitHub.repository(name)`, `read` and `write`, and calls `git.onProjectSaved(place)` after each save.

**In the interface:**

- `GitLayer(git)` once in the window: it does the work and shows every dialog.
- `GitPanelContent(git, document)` in the program's own panel, while `git.projectOf(document)` is not null, with `GIT_PANEL_TITLE`, `GitPanelIcon`
  and `GitPanelMark(git)` for its head.
- `GitHubActions.Open`, `Connect` and `Disconnect` among its commands and menus, each while it is `available(git)`; `GitExtension(git, id)` adds the
  git commands. The person's own keys are kept by that `id`.
- A page's save, where there is no file dialog, asks `SavedInPage.asFile` whether it is a file or a project on GitHub.
- `Languages.add(code, listOfNotNull(own, GitHubWords.files[code]))` for each language the program offers: German, Swedish, Japanese,
  Korean and both Chinese are there.

`Plans.kt`, in the interface module's tests, is a whole program of this kind.

## A fix alone

A fix that needn't wait for the next host goes out as the next last number of the host it is for: 0.70.1 on host 0.70.0. Only the
two modules and the list are published. The list 0.70.1 says host 0.70.0 and GitHub module 0.70.1; everything else in it stays as host
0.70.0 was published. The next host version brings all of them back to one number.

Actions, Publish, Run workflow: `version` 0.70.1, `github_for_host` 0.70.0, and `dry_run` first to try it. The same here:

```
./gradlew -Pversion=0.70.0 -PgithubVersion=0.70.1 :ditto-components-github-engine:publishToMavenLocal :ditto-components-github:publishToMavenLocal :ditto-versions:publishToMavenLocal
```

- The modules are then compiled against the published host 0.70.0, not against this checkout. A fix that uses anything newer
  doesn't build, and waits for the next host version.
- It removes and changes nothing public: `api/` may only gain lines. Another change of the API waits for the next host version too.
- A number is used once. If 0.70.1 was a fix alone, a fix of the host itself is 0.70.2, for all modules.

## Working on them

- A module of the host is named `HostModules.of(project, "toolkit-files")` in their build files, never `project(":toolkit-files")`,
  which would not be the published one in a fix alone.
- They hold no program's name or words: what differs between programs is passed in.
- `./gradlew updateKotlinAbi` records their public API in `api/`, as for every module.
- While a module holds no code it is neither published nor in the list.

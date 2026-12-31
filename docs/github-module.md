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

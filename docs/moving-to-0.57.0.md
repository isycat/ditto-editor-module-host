# Host 0.57.0

## One number for the host and all it brings

`com.isycat:ditto-versions` is a Gradle version catalog with every module of the host, compose-lib, Compose and Skia at the versions this
host was built and tested on. See the README, section 1, "One number for all of it".

Nothing has to change to take this host. A program that moves to the list:

- adds `versionCatalogs { create("host") { from("com.isycat:ditto-versions:0.57.0") } }` to its `settings.gradle.kts`;
- names `host.editor.module.frame`, `host.compose.lib.ditto` and so on in its build scripts;
- takes its own lines for the host, compose-lib, Compose's own build and Skia out of its catalog.

From then on one number changes with a new host. A program can still give one thing another version, `version("compose-lib", "…")` after
`from(…)`.

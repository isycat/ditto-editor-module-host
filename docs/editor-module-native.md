# The host and frame on native desktops

Isabella, 12-18: "WE DO NOT FORK COMPOSE". The host, the frame, the build logic and every program on them take
Compose only as JetBrains publishes it. Nothing here builds Compose or skiko from source.

## What JetBrains publishes (checked 12-18 on Maven Central: Compose 1.12.2, 1.13.0, 1.14.0-alpha01; skiko 0.158.0)

| Artifact | JVM desktop | wasmJs | linuxX64 | mingwX64 | macosArm64 |
|---|---|---|---|---|---|
| Compose runtime (`org.jetbrains.compose.runtime:runtime`) | yes | yes | yes | yes | yes |
| Compose UI, UI text and graphics, foundation | yes | yes | no | no | yes |
| skiko (Skia's Kotlin binding) | yes | yes | yes | no | yes |

## What follows

- The modules that draw (`toolkit-widgets`, `toolkit-app-shell`, `toolkit-dialogs`, `editor-module-api-ui`,
  `editor-module-host`, `editor-module-sample`, `editor-module-frame`, `editor-module-desktop-app`) build for the JVM
  and the browser. A desktop program draws on the JVM on Windows, Linux and macOS alike. A macOS-only native frame
  would be one system's feature alone (`platformCode`), so there is none.
- The modules on Compose's runtime alone (`toolkit-text`, `toolkit-model`, `editor-module-api`, `editor-module-bridge`)
  and those with no Compose (`toolkit-files`, `toolkit-shell`, `toolkit-crash`, `toolkit-libraries`, `toolkit-frames`,
  `toolkit-bugs`) keep their native targets. A module's native part runs beside a JVM host through `ModuleBridge`
  (docs/module-bridge.md).
- The 12-08 to 12-18 native frame (IDE-64) drew on `com.isycat.compose`, Compose built here from JetBrains' sources
  for Linux and Windows. It is removed with its build (`compose-native/`), its Gradle rule (`ComposeNativeVariants`),
  Skia's Windows DLL (`SkiaWindowsRuntime`) and its Publish job.

Should JetBrains publish Compose UI for Linux and Windows natively, the drawing modules take those targets again, all
three systems together.

# Host 0.64.0

A program without updates of its own changes nothing.

## Two keys for a program's updates

`UpdaterConfig` and `signReleaseTask` take `publicKeys`, a list: the key in use, and the next one, which is kept apart until it is needed.

```kotlin
UpdaterConfig("isycat/dittoCODE", publicKeys = listOf("<the key in use>", "<the next key>"))
signReleaseTask("signRelease", …, publicKeys = listOf("<the key in use>", "<the next key>"), …)
```

A key can then be rotated, or burned once it is stolen, and every copy goes on updating by itself ([updates.md](updates.md#changing-a-key)). A copy that carries
one key alone can never be given another, so a program's first release with updates should have both. `publicKey` still works, and is deprecated.

A copy whose keys are all too old for the newest release takes an older one that knows the later keys, and comes to the newest from there.

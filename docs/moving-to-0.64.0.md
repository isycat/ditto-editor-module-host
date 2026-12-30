# Host 0.64.0

A program without updates of its own changes nothing.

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

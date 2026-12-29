# Host 0.49.0

## Unsaved work is offered back whatever the next run's process id

A killed run's work was neither offered nor safe where the next run got its process id, as happens in Wine: the new run took it for its
own, wrote over it and deleted it as it quit (EDITOR-188). A run's name, which names its directory under `recovery` and ends its log
file's name, now has a random part after the process id, `4312-9f1c…`. Work kept by older hosts is still offered. A program changes nothing,
unless it reads the process id out of those names.

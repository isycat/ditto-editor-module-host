#!/usr/bin/env bash
# Updates a packaged notes program (updates.py) on this system: the JVM one, the native one, or on Linux, where one job builds both, each.
set -euo pipefail
system=$1 part=$2
case $system in
    windows) target=MingwX64 python=python screen=() ;;
    macos) target=MacosArm64 python=python3 screen=() ;;
    *) target=LinuxX64 python=python3 screen=(xvfb-run -a bash -c 'openbox & sleep 1; "$@"' updates) ;;
esac
case $part in
    jvm) kinds=(jvm) ;;
    native | start) kinds=(native) ;;
    *) kinds=(jvm native) ;;
esac
for kind in "${kinds[@]}"; do
    made=:editor-module-desktop-app:notesJars
    if [ "$kind" = native ]; then made=":editor-module-desktop-app:linkReleaseExecutable$target"; fi
    if [ "$kind" = native ] && [ "$system" = windows ]; then made=:editor-module-desktop-app:linkDebugSharedMingwX64; fi
    ./gradlew -Pditto.system="$system" :editor-module-desktop-app:packagingToolJars "$made" --max-workers=2
    ${screen[@]+"${screen[@]}"} "$python" .github/scripts/updates.py "$kind"
done

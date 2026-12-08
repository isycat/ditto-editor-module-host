#!/usr/bin/env bash
# How soon the notes program composes its first frame after its process starts, as the JVM program and as the native
# macOS one: five runs of each, taken in turn, and each's median.
set -euo pipefail
runs=5
native=editor-module-desktop-app/build/bin/macosArm64/releaseExecutable/notes.kexe
./gradlew -q :editor-module-desktop-app:linkReleaseExecutableMacosArm64 :editor-module-desktop-app:jvmMainClasses
export NOTES_PREFERENCES_HOME="$RUNNER_TEMP/notes-home"
millis() { grep -o 'first frame composed [0-9]*' | grep -o '[0-9]*$'; }
jvm=() nat=()
for i in $(seq $runs); do
    jvm+=("$(./gradlew -q --no-configuration-cache :editor-module-desktop-app:runJvm --args='--timed --quit-after 1' 2>/dev/null | millis)")
    nat+=("$("$native" --timed --quit-after 1 2>/dev/null | millis)")
done
median() { printf '%s\n' "$@" | sort -n | sed -n "$(( ($# + 1) / 2 ))p"; }
echo "JVM runs (ms): ${jvm[*]}; median $(median "${jvm[@]}")"
echo "native runs (ms): ${nat[*]}; median $(median "${nat[@]}")"

#!/usr/bin/env bash
# How soon the notes program composes its first frame after its process starts, as the JVM program and as the native
# macOS one: five runs of each, taken in turn, and each's median.
set -euo pipefail
runs=5
native=editor-module-desktop-app/build/bin/macosArm64/releaseExecutable/notes.kexe
./gradlew -q -Pditto.system=macos :editor-module-desktop-app:linkReleaseExecutableMacosArm64 :editor-module-desktop-app:jvmMainClasses
export NOTES_PREFERENCES_HOME="$RUNNER_TEMP/notes-home"
# The run's first-frame time; a run that prints none fails the step with what it printed.
millis() {
    local out
    out=$("$@" 2>&1) || true
    grep -o 'first frame composed [0-9]*' <<<"$out" | grep -o '[0-9]*$' || { printf '%s printed no first frame:\n%s\n' "$*" "$out" >&2; return 1; }
}
jvm=() nat=()
for i in $(seq $runs); do
    jvm+=("$(millis ./gradlew -q --no-configuration-cache :editor-module-desktop-app:runJvm --args='--timed --quit-after 1')")
    nat+=("$(millis "$native" --timed --quit-after 1)")
done
median() { printf '%s\n' "$@" | sort -n | sed -n "$(( ($# + 1) / 2 ))p"; }
echo "JVM runs (ms): ${jvm[*]}; median $(median "${jvm[@]}")"
echo "native runs (ms): ${nat[*]}; median $(median "${nat[@]}")"

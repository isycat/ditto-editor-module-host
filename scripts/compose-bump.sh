#!/usr/bin/env bash
# Moves the host to the latest stable Compose Multiplatform release and the skiko release it takes, and checks that
# compose-native (Compose's own sources at that release, plus our Linux and Windows platform layer) still builds and
# draws as the JVM does. Run from the host's root: bash scripts/compose-bump.sh [version]
# With no version, the newest stable release on Maven Central (no alpha, beta, rc or dev). It changes
# gradle/libs.versions.toml only. Where Compose added or split a module (1.13's ui-skiko), the linuxX64 compile fails
# naming what it lacks, and compose-native's module table (compose-native/build.gradle.kts) changes by hand.
set -euo pipefail
cd "$(dirname "$0")/.."
# Google's mirror of Maven Central: Central itself answers 429 to busy cloud addresses.
central=${MAVEN_CENTRAL:-https://maven-central.storage-download.googleapis.com/maven2}
catalog=gradle/libs.versions.toml

latest() {
    curl -sSfL "$central/org/jetbrains/compose/ui/ui/maven-metadata.xml" |
        sed -n 's:.*<version>\([0-9]*\.[0-9]*\.[0-9]*\)</version>.*:\1:p' | sort -t. -k1,1n -k2,2n -k3,3n | tail -1
}
compose=${1:-$(latest)}
# The skiko the release draws with, as its JVM graphics library names it.
skiko=$(curl -sSfL "$central/org/jetbrains/compose/ui/ui-graphics-desktop/$compose/ui-graphics-desktop-$compose.pom" |
    grep -A1 '<artifactId>skiko' | sed -n 's:.*<version>\(.*\)</version>.*:\1:p' | head -1)
[ -n "$skiko" ] || { echo "Compose $compose names no skiko" >&2; exit 1; }
current=$(sed -n 's/^compose *= *"\(.*\)"/\1/p' "$catalog")
echo "Compose $current -> $compose, skiko $(sed -n 's/^skiko *= *"\(.*\)"/\1/p' "$catalog") -> $skiko"

sed -i "s/^compose *= *\".*\"/compose = \"$compose\"/; s/^skiko *= *\".*\"/skiko = \"$skiko\"/" "$catalog"

# Linux builds here; Windows needs the Skia DLL for this skiko (compose-native/skia-windows, -Pditto.skia.windows).
./gradlew -p compose-native compileKotlinLinuxX64
./gradlew -p compose-native publishLinuxX64PublicationToMavenLocal
echo "Compose $compose builds for linuxX64 (in Maven local). Next: the Windows DLL for skiko $skiko, the publish (publish.yml what=compose-native), then :editor-module-frame:nativePicture on each system."

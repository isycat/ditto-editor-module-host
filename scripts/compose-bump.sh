#!/usr/bin/env bash
# Moves the host (and sibling ../compose-kmp if present) to the latest stable Compose Multiplatform release
# and the skiko release it takes. Run from the host's root: bash scripts/compose-bump.sh [version]
# With no version, picks the newest stable release on Maven Central (no alpha, beta, rc or dev).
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
# compose-kmp's newest build of that release: the native programs' Compose. None yet means it is to be published first.
kmp=$(curl -sSfL "https://repo.isycat.com/com/isycat/compose/foundation/maven-metadata.xml" |
    sed -n "s:.*<version>\($compose-[0-9]*\)</version>.*:\1:p" | sort -t- -k2,2n | tail -1)
if [ -n "$kmp" ]; then
    sed -i "s/^composekmp *= *\".*\"/composekmp = \"$kmp\"/" "$catalog"
    echo "compose-kmp $kmp. Its skiko's revision for macOS is SkikoOnMacos.REVISION in ditto-build-logic."
else
    echo "compose-kmp has no build of Compose $compose yet: publish one, then set composekmp in $catalog"
fi

if [ -d "../compose-kmp" ]; then
    sed -i "s/^compose *= *\".*\"/compose = \"$compose\"/; s/^skiko *= *\".*\"/skiko = \"$skiko\"/" "../compose-kmp/gradle/libs.versions.toml"
    (cd "../compose-kmp" && ./gradlew compileKotlinLinuxX64 publishLinuxX64PublicationToMavenLocal)
    echo "Updated ../compose-kmp and built linuxX64 (in Maven local). Push ../compose-kmp to publish linuxX64 + mingwX64."
else
    echo "Updated $catalog. Bump and publish https://github.com/isycat/compose-kmp for Compose $compose / skiko $skiko."
fi

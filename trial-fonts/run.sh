# $1 = the system's runtime: windows-x64 or linux-x64
set -e
M=https://maven-central.storage-download.googleapis.com/maven2/org/jetbrains
mkdir -p jars; cd jars
for u in skiko/skiko-awt/0.156.1/skiko-awt-0.156.1.jar skiko/skiko-awt-runtime-$1/0.156.1/skiko-awt-runtime-$1-0.156.1.jar kotlin/kotlin-stdlib/2.4.21/kotlin-stdlib-2.4.21.jar kotlinx/kotlinx-coroutines-core-jvm/1.10.2/kotlinx-coroutines-core-jvm-1.10.2.jar; do curl -sfLO $M/$u; done
cd ..
javac -cp "jars/*" -d out trial-fonts/Fonts.java
S=':'; [ "$1" = windows-x64 ] && S=';'
for i in 1 2 3 4 5; do for w in cold warm; do java -cp "out${S}jars/*" Fonts fonts/compose-lib-ditto/src/commonMain/resources/ditto-fonts $w; done; done

#!/usr/bin/env bash
# TRIAL: which native test of the frame hangs on a Mac, and where it stands.
./gradlew -Pditto.system=macos :editor-module-frame:linkDebugTestMacosArm64 :editor-module-frame:dittoFonts || exit 1
kexe=$(find "$PWD/editor-module-frame/build/bin/macosArm64/debugTest" -name test.kexe | head -1)
fonts=$PWD/editor-module-frame/build/ditto-fonts
mkdir -p editor-module-frame/build/pictures
export FRAME_PICTURES="$PWD/editor-module-frame/build/pictures" TOOLKIT_SYMBOLS="$PWD/toolkit-widgets/src/commonMain/resources/fonts/toolkit-symbols.ttf" DITTO_FONTS="$fonts"
echo "kexe=$kexe fonts=$fonts"
defaults write com.apple.CrashReporter DialogType none
run() { # name, seconds, arguments
    name=$1; most=$2; shift 2
    "$kexe" --ktest_logger=GTEST "$@" > out.log 2>&1 &
    pid=$!; began=$SECONDS
    while kill -0 $pid 2>/dev/null; do
        if [ $((SECONDS - began)) -ge "$most" ]; then
            echo "HANGS $name after $most s; last said:"; tail -12 out.log
            pgrep -fl test.kexe
            for p in $(pgrep test.kexe); do echo "--- stack of $p"; sample "$p" 2 2>/dev/null | sed -n '/Call graph/,/Total number/p' | cut -c1-200 | head -120; done
            screencapture -x "editor-module-frame/build/pictures/hang-$name.png"
            pkill -9 test.kexe; wait $pid 2>/dev/null; return
        fi
        sleep 1
    done
    wait $pid; echo "ENDED $name code $? in $((SECONDS - began)) s"; grep -E "FAILED|Error|Exception|expected" out.log | head -8
}
round=0
while [ $SECONDS -lt 2700 ]; do
    round=$((round + 1))
    # Every other round on a busy machine, as beside a build.
    busy=""; if [ $((round % 2)) = 0 ]; then for c in 1 2 3; do (while :; do :; done) & busy="$busy $!"; done; fi
    run "whole-$round" 240
    [ -n "$busy" ] && kill $busy 2>/dev/null
done

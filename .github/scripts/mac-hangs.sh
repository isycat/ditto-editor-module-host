#!/usr/bin/env bash
# Runs beside a Mac's native tests: a test program still there after $1 seconds hangs, as it takes two minutes in all.
# Says where each of its threads stands and ends it, so the run fails at once with that, not at its time limit with nothing.
most=${1:-600}
seconds() { ps -o etime= -p "$1" | awk -F'[-:]' '{ s = 0; for (i = 1; i <= NF; i++) s = s * (NF == 4 && i == 2 ? 24 : 60) + $i; print s + 0 }'; }
while sleep 20; do
    for pid in $(pgrep test.kexe); do
        at=$(seconds "$pid")
        [ "${at:-0}" -ge "$most" ] || continue
        echo "== test.kexe $pid hangs, $at s after it started: $(ps -o command= -p "$pid" | cut -c1-300)"
        sample "$pid" 2 2>/dev/null | sed -n '/Call graph/,/Total number/p' | cut -c1-240 | head -200
        kill -9 "$pid"
    done
done

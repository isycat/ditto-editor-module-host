#!/usr/bin/env bash
# Where each process that crashed on this Mac stood, by the system's own reports: a native test that takes its process
# down leaves no message of its own. The system writes a report some seconds after the crash.
shopt -s nullglob
sleep "${1:-10}"
for report in ~/Library/Logs/DiagnosticReports/*.ips; do
    python3 - "$report" <<'PY'
import json, sys
text = open(sys.argv[1], errors="replace").read()
head, _, body = text.partition("\n")
try:
    crash = json.loads(body)
except ValueError:
    sys.exit()
if "threads" not in crash:
    sys.exit()
print("== crash of", crash.get("procName"), crash.get("captureTime"))
print(crash.get("exception"), crash.get("termination"), crash.get("asi"))
images = crash.get("usedImages", [])
for thread in crash["threads"]:
    if not thread.get("triggered"):
        continue
    print("thread", thread.get("name") or thread.get("queue") or thread.get("id"))
    for frame in thread["frames"][:60]:
        image = images[frame["imageIndex"]].get("name") if frame.get("imageIndex", -1) < len(images) else "?"
        print("   ", image, frame.get("symbol") or hex(frame.get("imageOffset", 0)), "+", frame.get("symbolLocation", ""))
PY
done

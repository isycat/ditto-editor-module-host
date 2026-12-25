"""Runs each program in turns, a few at once, for the seconds given, and counts the runs still there after 6 s; then times each up to main, alone."""
import subprocess, sys, time, collections, statistics
seconds, at_once, exes = float(sys.argv[1]), int(sys.argv[2]), dict(a.split("=", 1) for a in sys.argv[3:])
ran, hung, other = (collections.Counter() for _ in range(3)); live = []; n = 0; names = list(exes); until = time.time() + seconds
while live or time.time() < until:
    while len(live) < at_once and time.time() < until:
        name = names[n % len(names)]; n += 1
        live.append((name, time.time(), subprocess.Popen([exes[name]], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)))
    for x in list(live):
        name, began, p = x
        if p.poll() is not None:
            out = p.stdout.read(); ran[name] += 1; live.remove(x)
            if p.returncode or "ended" not in out: other[name] += 1; print("OTHER", name, p.returncode, out[-600:], flush=True)
        elif time.time() - began > 6: ran[name] += 1; hung[name] += 1; p.kill(); p.wait(); live.remove(x)
    time.sleep(.01)
times = collections.defaultdict(list)
for i in range(150):
    for name in names:
        began = time.perf_counter(); subprocess.run([exes[name], "main"], capture_output=True, check=True); times[name].append((time.perf_counter() - began) * 1000)
for name in names:
    t = sorted(times[name]); print(f"== {name}: runs {ran[name]} hung {hung[name]} other {other[name]}; start to end of an empty main, ms: median {statistics.median(t):.2f}, quarter {t[len(t)//4]:.2f}, least {t[0]:.2f}")

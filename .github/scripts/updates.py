#!/usr/bin/env python3
"""
Updates a packaged notes program from one version to the next as a person's is (docs/updates.md), off a server of its own
that answers as GitHub does: the program is packed and signed with the toolkit's own tool, started, and has to put the next
version in its place, which then has to run and let go of the one before. Once for the next launch, unseen, and once asked
and answered "Now" by the keyboard, where the next version has to open by itself with the same file. The program carries two
keys, and the next version is signed with the second, as after a change of keys.

    updates.py native|jvm [--keep]

Run from the repository's root once its build has made what it packs:
    ./gradlew :editor-module-desktop-app:packagingToolJars and, for native, :editor-module-desktop-app:linkReleaseExecutable<target>
    (on Windows linkDebugSharedMingwX64, as its launcher runs a native program as a library),
    for jvm, :editor-module-desktop-app:notesJars
"""
import base64, hashlib, http.server, json, os, pathlib, re, shutil, signal, subprocess, sys, tempfile, threading, time

kind = sys.argv[1]
windows, mac = sys.platform == "win32", sys.platform == "darwin"
system = "windows-x64" if windows else "macos-arm64" if mac else "linux-x64"
module = pathlib.Path("editor-module-desktop-app/build")
work = pathlib.Path(tempfile.mkdtemp(prefix="notes-updates-")).resolve()
java = pathlib.Path(os.environ["JAVA_HOME"]) / "bin" if "JAVA_HOME" in os.environ else None
OLD, NEW = "1.3.0", "1.4.0"


def tool(name):
    return str(java / name) if java else name


def cli(*args, **more):
    return subprocess.run([tool("java"), "-cp", str(module / "updates/tool/*"), "toolkit.packaging.Cli", *map(str, args)], check=True, stdout=subprocess.PIPE, text=True, **more).stdout


pages, asked = {}, set()


class GitHub(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        path = self.path.split("?")[0]
        asked.add(path)
        body = pages.get(path.removeprefix("/stored"))
        part = re.fullmatch(r"bytes=(\d+)-(\d+)", self.headers.get("Range") or "")
        status = 404 if body is None else 200
        location = None
        if body is not None and path.startswith("/isycat/"):
            status, location, body = 302, "/stored" + path, b""
        elif body is not None and part:
            status, body = 206, body[int(part[1]):int(part[2]) + 1]
        self.send_response(status)
        if location:
            self.send_header("Location", location)
        self.send_header("Content-Length", str(len(body or b"")))
        self.end_headers()
        self.wfile.write(body or b"")

    def log_message(self, format, *args):
        print("server:", format % args, self.headers.get("Range") or "")


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), GitHub)
threading.Thread(target=server.serve_forever, daemon=True).start()
address = f"http://127.0.0.1:{server.server_port}"


def new_key():
    """A new key to sign with, and its public half."""
    made = subprocess.run([tool("java"), "-cp", str(module / "updates/tool/*"), "toolkit.packaging.Cli", "release-key", "new"], check=True, capture_output=True, text=True)
    return made.stdout.strip(), re.search(r"public half: ([0-9a-f]{128})", made.stderr)[1]


(_, first), (key, second) = new_key(), new_key()


def package(version):
    """The notes program of [version], as it ships: one file, or on a Mac its bundle."""
    into = work / version
    into.mkdir()
    updates = f"{version}\n{first} {second}\n{address}\n"
    image = into / ("notes.app" if mac else "image")
    launcher = "notes.exe" if windows else "notes"
    if kind == "native":
        target = "mingwX64" if windows else "macosArm64" if mac else "linuxX64"
        beside = image / "Contents/MacOS" if mac else image
        shutil.copytree(module / f"bin/{target}" / ("debugShared" if windows else "releaseExecutable"), beside, ignore=shutil.ignore_patterns("*.dSYM"))
        if windows:
            launcher = "notes.dll"
        else:
            (beside / "notes.kexe").rename(beside / "notes")
        (beside / "updates").write_text(updates)
        if mac:
            (image / "Contents/Info.plist").write_text(f'<?xml version="1.0" encoding="UTF-8"?>\n<plist version="1.0"><dict><key>CFBundleExecutable</key><string>notes</string><key>CFBundleIdentifier</key><string>com.isycat.notes</string><key>CFBundlePackageType</key><string>APPL</string><key>CFBundleShortVersionString</key><string>{version}</string></dict></plist>\n')
    else:
        subprocess.run([tool("jpackage"), "--type", "app-image", "--name", "notes", "--input", str(module / "updates/jars"), "--dest", str(into / "jpackage"),
                        "--main-jar", next((module / "updates/jars").glob("*editor-module-desktop-app-jvm*.jar")).name, "--main-class", "com.isycat.editormodule.desktopapp.MainKt",
                        "--app-version", version, "--java-options", "-Dnotes.updates=$APPDIR/updates", "--java-options", "--enable-native-access=ALL-UNNAMED"], check=True)
        (into / "jpackage" / image.name if mac else into / "jpackage/notes").rename(image)
        (image / ("Contents/app" if mac else "app" if windows else "lib/app") / "updates").write_text(updates)
        launcher = "notes.exe" if windows else "bin/notes"
    if mac:
        subprocess.run(["codesign", "--force", "--deep", "--sign", "-", str(image)], check=True)
        return image
    program = into / ("notes.exe" if windows else "notes")
    print(cli("single-file", image, program, "--launcher", launcher, "--product", "notes"))
    return program


def released(program):
    """What a release has of [program]: the file itself, on a Mac a zip of the bundle."""
    if not mac:
        return program
    packed = program.parent / "notes-mac.zip"
    subprocess.run(["ditto", "-c", "-k", "--keepParent", str(program), str(packed)], check=True)
    return packed


old, new = package(OLD), package(NEW)
asset = released(new)
manifest = work / "update.json"
print(cli("sign-release", manifest, "--program", "notes", "--version", NEW, "--public", first, "--public", second, f"{system}={asset}", input=key))
at = f"/isycat/notes/releases/download/release-{NEW}"
pages["/repos/isycat/notes/releases"] = json.dumps([{"tag_name": f"release-{NEW}", "assets": [{"name": "update.json"}]}]).encode()
pages[f"{at}/update.json"] = manifest.read_bytes()
pages[f"{at}/{asset.name}"] = asset.read_bytes()

apps = work / "apps of mine"
apps.mkdir()
program = apps / old.name
(shutil.copytree if mac else shutil.copy2)(old, program, **({"symlinks": True} if mac else {}))
home = work / "home"
preferences = home / "notes/preferences"
preferences.mkdir(parents=True)
environment = {**os.environ, "NOTES_PREFERENCES_HOME": str(home)}
print(f"program {program}\nhome {home}\nserver {address}\nupdates for {system}")
if "--keep" in sys.argv:
    print("ready", flush=True)
    threading.Event().wait()


def version():
    """The version in the program's place, by what its file is; None while it is neither."""
    def of(path):
        file = path / "Contents/Info.plist" if mac else path
        return hashlib.sha256(file.read_bytes()).hexdigest() if file.exists() else None
    return {of(old): OLD, of(new): NEW}.get(of(program))


def kept(name):
    file = preferences / name
    return file.read_text() if file.exists() else ""


def trying():
    """Whether the version in the program's place is still kept an eye on, the one before it beside it."""
    word = apps / ".notes.update"
    return word.exists() and "trying" in word.read_text()


def run(what, done, seconds):
    """Starts the program, and ends it once it has [done] what it is to do."""
    executable = program / "Contents/MacOS/notes" if mac else program
    said = open(work / f"{what}.log", "wb")
    process = subprocess.Popen([str(executable)], env=environment, stdout=said, stderr=subprocess.STDOUT)
    since = time.time()
    try:
        while not done():
            if process.poll() is not None or time.time() - since > seconds:
                raise SystemExit(f"{what}: " + (f"the program ended ({process.returncode})" if process.poll() is not None else f"nothing after {seconds} s"))
            time.sleep(0.5)
        print(f"{what}: done after {time.time() - since:.0f} s")
    finally:
        process.kill()
        process.wait()
        # A single file starts the program it unpacked, which ends with it.
        time.sleep(3)
        print((work / f"{what}.log").read_text(errors="replace")[-3000:])
        for log in sorted((home / "notes").rglob("*.log")):
            print(f"--- {log.name}\n{log.read_text(errors='replace')[-3000:]}")
        print("beside it:", sorted(file.name for file in apps.iterdir()), "kept:", {file.name: file.read_text() for file in preferences.glob("update*")})


# As the person chose "For next launch" before, and closed the program too soon.
(preferences / "update.next").write_text(NEW)
run("the old version", lambda: version() == NEW and trying(), 240)
def left():
    return [file.name for file in apps.iterdir() if ".prev" in file.name or ".new" in file.name]


# It says that it runs well and then takes the version before it away, a whole directory on a Mac: ended between the two it leaves that to its next start.
run("the new version", lambda: not trying() and (windows or not left()), 120)
assert version() == NEW
print(f"updated from {OLD} to {NEW} on {system}, for the next launch")

# "Now": the program asks, is answered by Enter, and the next version opens in its place, with the file that was open.
apps, home = work / "apps for now", work / "home for now"
preferences = home / "notes/preferences"
program = apps / old.name
apps.mkdir()
preferences.mkdir(parents=True)
environment["NOTES_PREFERENCES_HOME"] = str(home)
(shutil.copytree if mac else shutil.copy2)(old, program, **({"symlinks": True} if mac else {}))
note = work / "kept open.note"
note.write_text("note:written")
asked.clear()


FRONT = """
$ProgressPreference = 'SilentlyContinue'
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class Front {
    public struct Rect { public int Left, Top, Right, Bottom; }
    [DllImport("user32.dll")] static extern bool ShowWindow(IntPtr window, int how);
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr window);
    [DllImport("user32.dll")] static extern bool BringWindowToTop(IntPtr window);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr window, out uint process);
    [DllImport("user32.dll")] static extern bool AttachThreadInput(uint one, uint other, bool attach);
    [DllImport("kernel32.dll")] static extern uint GetCurrentThreadId();
    [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr window, out Rect at);
    [DllImport("user32.dll")] static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] static extern void mouse_event(uint what, uint x, uint y, uint data, UIntPtr more);
    public static void Minimize(IntPtr window) { ShowWindow(window, 6); }
    public static uint Process() { uint process; GetWindowThreadProcessId(GetForegroundWindow(), out process); return process; }
    public static void Take(IntPtr window) {
        uint process, thread = GetWindowThreadProcessId(GetForegroundWindow(), out process), own = GetCurrentThreadId();
        bool attached = thread != 0 && thread != own && AttachThreadInput(own, thread, true);
        BringWindowToTop(window);
        SetForegroundWindow(window);
        if (attached) AttachThreadInput(own, thread, false);
    }
    public static void Click(IntPtr window) {
        Rect at;
        GetWindowRect(window, out at);
        SetCursorPos(at.Left + 350, at.Top + 25);
        mouse_event(2, 0, 0, 0, UIntPtr.Zero);
        mouse_event(4, 0, 0, 0, UIntPtr.Zero);
    }
}
'@
$ours = @(IDS)
$windows = Get-Process | ? { $_.MainWindowHandle -ne 0 }
$windows | ? { $ours -notcontains $_.Id -and $_.ProcessName -ne 'explorer' } | % { "now: put away: $($_.ProcessName)"; [Front]::Minimize($_.MainWindowHandle) }
$window = ($windows | ? { $ours -contains $_.Id } | select -First 1).MainWindowHandle
if (!$window) { 'now: no window yet'; exit }
Start-Sleep -Milliseconds 500
if ($ours -notcontains [Front]::Process()) { [Front]::Take($window); Start-Sleep -Milliseconds 500 }
# As a person would, on its title bar.
if ($ours -notcontains [Front]::Process()) { 'now: a click'; [Front]::Click($window); Start-Sleep -Milliseconds 500 }
$front = [Front]::Process()
"now: in front: $front $((Get-Process -Id $front -ErrorAction SilentlyContinue).ProcessName), ours: $ours"
if ($ours -contains $front) { (New-Object -Com WScript.Shell).SendKeys('{ENTER}{ENTER}') }
"""


def enter():
    """Enter, twice, as an impatient person does: the second answers nothing."""
    if windows:
        # The runner's own console may stand in front, or the desktop, and Windows guards that place: the console is put away, and the program's window put in front.
        script = FRONT.replace("IDS", ",".join(map(str, running())))
        subprocess.run(["powershell", "-NoProfile", "-EncodedCommand", base64.b64encode(script.encode("utf-16-le")).decode()], check=True)
    elif mac:
        subprocess.run(["osascript", *(["-e", 'tell application "System Events" to key code 36', "-e", "delay 0.25"] * 2)], check=True)
    else:
        subprocess.run(["xdotool", "key", "--delay", "250", "Return", "Return"], check=True)


def running():
    """The processes started from the program's file: their ids and command lines."""
    if windows:
        listed = subprocess.run(["powershell", "-NoProfile", "-Command", "Get-CimInstance Win32_Process | % { \"$($_.ProcessId) $($_.CommandLine)\" }"], capture_output=True, text=True, errors="replace").stdout
    else:
        listed = subprocess.run(["ps", "-A", "-ww", "-o", "pid=,args="], capture_output=True, text=True, errors="replace").stdout
    return {int(line.split()[0]): line for line in listed.splitlines() if str(program) in line and line.split()[0].isdigit()}


def until(what, done, seconds):
    since = time.time()
    while not done():
        if time.time() - since > seconds:
            picture()
            raise SystemExit(f"now: {what}: not after {seconds} s; running: {running()}")
        time.sleep(0.5)
    print(f"now: {what}: {time.time() - since:.0f} s", flush=True)


pressed = []


def answered():
    """
    Whether the download began. The program asks once it has read update.json, and nothing outside it says that its question
    shows: Enter is pressed a while after, and again long after where that came too early, as the machine may be slow.
    """
    if f"{at}/{asset.name}" in asked:
        return True
    if f"{at}/update.json" in asked:
        pressed or pressed.append(time.time() - 15)
        if time.time() - pressed[-1] > 20:
            pressed.append(time.time())
            print("now: Enter", flush=True)
            enter()
    return False


def picture():
    """The screen as it is, said in the log: what stood there where the program did not do as it was to."""
    file = work / "screen.png"
    if windows:
        subprocess.run(["powershell", "-NoProfile", "-Command", "Add-Type -A System.Windows.Forms,System.Drawing;$b=[Windows.Forms.Screen]::PrimaryScreen.Bounds;"
                        f"$i=New-Object Drawing.Bitmap $b.Width,$b.Height;[Drawing.Graphics]::FromImage($i).CopyFromScreen(0,0,0,0,$i.Size);$i.Save('{file}')"])
    elif mac:
        subprocess.run(["screencapture", "-x", str(file)])
    if file.exists():
        print("picture-base64 screen.png", base64.b64encode(file.read_bytes()).decode())


said = open(work / "now.log", "wb")
first = subprocess.Popen([str(program / "Contents/MacOS/notes" if mac else program), str(note)], env=environment, stdout=said, stderr=subprocess.STDOUT)
try:
    until("answered", answered, 180)
    until("the new version is in place", lambda: version() == NEW, 240)
    until("the old one ended", lambda: first.poll() is not None, 60)
    until("the new one opened by itself, with the same file", lambda: any(note.name in line for line in running().values()), 60)
    until("it runs well, and let go of the one before", lambda: not trying() and (windows or not left()), 120)
    assert first.returncode == 0, f"the old version ended with {first.returncode}"
    assert running(), "the new version did not stay"
finally:
    for process in running():
        try:
            os.kill(process, signal.SIGTERM if windows else signal.SIGKILL)
        except OSError:
            pass
    time.sleep(3)
    print((work / "now.log").read_text(errors="replace")[-3000:])
    for log in sorted((home / "notes").rglob("*.log")):
        print(f"--- {log.name}\n{log.read_text(errors='replace')[-3000:]}")
    print("beside it:", sorted(file.name for file in apps.iterdir()))
print(f"updated from {OLD} to {NEW} on {system}, now")
server.shutdown()
shutil.rmtree(work, ignore_errors=True)

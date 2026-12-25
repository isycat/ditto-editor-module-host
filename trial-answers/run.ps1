# Starts the notes program of each version in turn under a processor limit, presses in its document as soon as its
# window shows, and prints how long the answer took.
param([string]$Root, [int]$Runs = 4, [int[]]$Rates = @(2500, 625))
Add-Type @"
using System; using System.Diagnostics; using System.Runtime.InteropServices; using System.Text;
public static class W {
  delegate bool Each(IntPtr h, IntPtr p);
  [DllImport("user32.dll")] static extern bool EnumWindows(Each e, IntPtr p);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [StructLayout(LayoutKind.Sequential)] public struct R { public int l, t, r, b; }
  [DllImport("user32.dll")] static extern bool GetClientRect(IntPtr h, out R r);
  [DllImport("user32.dll")] static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);
  [DllImport("kernel32.dll", CharSet=CharSet.Unicode)] static extern IntPtr CreateJobObject(IntPtr a, string n);
  [DllImport("kernel32.dll")] static extern bool AssignProcessToJobObject(IntPtr j, IntPtr p);
  [DllImport("kernel32.dll")] static extern bool SetInformationJobObject(IntPtr j, int c, uint[] i, uint n);
  public static bool Limit(Process p, uint rate) {
    IntPtr j = CreateJobObject(IntPtr.Zero, null);
    return SetInformationJobObject(j, 15, new uint[] { 5, rate }, 8) && AssignProcessToJobObject(j, p.Handle);
  }
  public static IntPtr Shown(uint pid) {
    IntPtr found = IntPtr.Zero;
    EnumWindows((h, x) => { uint o; GetWindowThreadProcessId(h, out o); R r;
      if (o == pid && IsWindowVisible(h) && GetClientRect(h, out r) && r.r > 300 && r.b > 200) { found = h; return false; } return true; }, IntPtr.Zero);
    return found;
  }
  public static void Press(IntPtr h) {
    R r; GetClientRect(h, out r); IntPtr at = (IntPtr)(((r.b / 2) << 16) | (r.r / 2));
    PostMessage(h, 0x200, IntPtr.Zero, at); PostMessage(h, 0x201, (IntPtr)1, at); PostMessage(h, 0x202, IntPtr.Zero, at);
  }
  public static long Now() { return DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(); }
}
"@
$file = "$Root\one.note"; [IO.File]::WriteAllText($file, "note: one")
foreach ($rate in $Rates) { foreach ($n in 1..$Runs) { foreach ($v in @("41", "43")) {
    $at = "$Root\home"; Remove-Item -Recurse -Force $at -ErrorAction SilentlyContinue; New-Item -ItemType Directory $at | Out-Null
    $env:USERPROFILE = $at
    $quit = if ($rate -lt 1000) { 25 } else { 10 }
    $s = New-Object System.Diagnostics.ProcessStartInfo "$Root\$v\notes.exe", "--timed --quit-after $quit `"$file`""
    $s.UseShellExecute = $false; $s.RedirectStandardOutput = $true; $s.WorkingDirectory = "$Root\$v"
    $begun = [W]::Now(); $p = [System.Diagnostics.Process]::Start($s)
    $limited = [W]::Limit($p, $rate)
    $out = $p.StandardOutput.ReadToEndAsync()
    $h = [IntPtr]::Zero
    while ($h -eq [IntPtr]::Zero -and -not $p.HasExited) { Start-Sleep -Milliseconds 5; $h = [W]::Shown($p.Id) }
    $shown = [W]::Now(); [W]::Press($h)
    Start-Sleep 5; $again = [W]::Now(); [W]::Press($h)
    if (-not $p.WaitForExit(90000)) { $p.Kill() }
    $t = $out.Result
    $first = if ($t -match 'answer 1 heard (\d+) drawn (\d+)') { "heard $([long]$Matches[1] - $shown) drawn $([long]$Matches[2] - $shown)" } else { "none" }
    $second = if ($t -match 'answer 2 heard (\d+) drawn (\d+)') { "heard $([long]$Matches[1] - $again) drawn $([long]$Matches[2] - $again)" } else { "none" }
    $doc = if ($t -match 'probe shown (\d+)') { [long]$Matches[1] - $shown } else { "none" }
    Write-Host "rate $rate v$v limited=$limited window $($shown - $begun) | document $doc | first answer $first | later answer $second | cpu $([int]$p.TotalProcessorTime.TotalMilliseconds)"
} } }

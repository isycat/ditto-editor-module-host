# Starts the notes program with each way of opening the fonts in turn, and prints how long until its window shows.
param([string]$Root, [int]$Runs = 40, [string[]]$Modes = @("0", "1", "2"))
Add-Type @"
using System; using System.Diagnostics; using System.Runtime.InteropServices; using System.Threading;
public static class W {
  delegate bool Each(IntPtr h, IntPtr p);
  [DllImport("user32.dll")] static extern bool EnumWindows(Each e, IntPtr p);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
  [StructLayout(LayoutKind.Sequential)] public struct R { public int l, t, r, b; }
  [DllImport("user32.dll")] static extern bool GetClientRect(IntPtr h, out R r);
  [DllImport("kernel32.dll", CharSet=CharSet.Unicode)] static extern IntPtr CreateJobObject(IntPtr a, string n);
  [DllImport("kernel32.dll")] static extern bool AssignProcessToJobObject(IntPtr j, IntPtr p);
  [DllImport("kernel32.dll")] static extern bool SetInformationJobObject(IntPtr j, int c, uint[] i, uint n);
  static bool Shown(uint pid) {
    bool found = false;
    EnumWindows((h, x) => { uint o; GetWindowThreadProcessId(h, out o); R r;
      if (o == pid && IsWindowVisible(h) && GetClientRect(h, out r) && r.r > 300 && r.b > 200) { found = true; return false; } return true; }, IntPtr.Zero);
    return found;
  }
  // Milliseconds until its window shows, or -1.
  public static double Start(ProcessStartInfo s, uint rate, out Process p) {
    var w = Stopwatch.StartNew(); p = Process.Start(s);
    if (rate > 0) { IntPtr j = CreateJobObject(IntPtr.Zero, null); SetInformationJobObject(j, 15, new uint[] { 5, rate }, 8); AssignProcessToJobObject(j, p.Handle); }
    while (w.ElapsedMilliseconds < 20000 && !p.HasExited) { if (Shown((uint)p.Id)) return w.Elapsed.TotalMilliseconds; Thread.Sleep(0); }
    return -1;
  }
}
"@
Get-ChildItem -Recurse "$Root\a" | Select-Object -ExpandProperty Name | Out-String | Write-Host
$file = "$Root\one.note"; [IO.File]::WriteAllText($file, "note: one")
function Median($x) { $y = @($x | Sort-Object); if ($y.Count) { $y[[int][math]::Floor($y.Count / 2)] } }
foreach ($rate in 0, 2500) {
    $shown = @{}; $composed = @{}; $failed = @{}; $said = @{}
    foreach ($m in $Modes) { $shown[$m] = @(); $composed[$m] = @(); $failed[$m] = 0 }
    foreach ($n in 0..$Runs) { foreach ($k in 0..($Modes.Count - 1)) {
        $m = $Modes[($k + $n) % $Modes.Count]
        $home1 = "$Root\home"; Remove-Item -Recurse -Force $home1 -ErrorAction SilentlyContinue; New-Item -ItemType Directory $home1 | Out-Null
        $env:USERPROFILE = $home1; $env:DITTO_TRIAL = $m
        $s = New-Object System.Diagnostics.ProcessStartInfo "$Root\a\notes.exe", "--timed --quit-after 1 `"$file`""
        $s.UseShellExecute = $false; $s.RedirectStandardOutput = $true; $s.WorkingDirectory = "$Root\a"
        $p = $null; $t = [W]::Start($s, $rate, [ref]$p)
        $out = $p.StandardOutput.ReadToEndAsync()
        if (-not $p.WaitForExit(30000)) { $p.Kill(); $failed[$m]++; continue }
        if ($n -eq 0) { Write-Host "mode $m $($out.Result)"; continue }
        if ($t -lt 0 -or $p.ExitCode -ne 0) { $failed[$m]++; continue }
        $shown[$m] += $t
        if ($out.Result -match 'first frame composed (\d+) ms') { $composed[$m] += [int]$Matches[1] }
        if ($out.Result -match 'fonts ahead.*') { $said[$m] = $Matches[0] }
    } }
    foreach ($m in $Modes) {
        $y = @($shown[$m] | Sort-Object)
        # Each start against the plain one of its round.
        Write-Host ("rate $rate mode $m n $($y.Count) failed $($failed[$m]) | shows: median {0:n1} quarter {1:n1} | composed {2} | {3}" -f (Median $y), $y[[int]($y.Count / 4)], (Median $composed[$m]), $said[$m])
    }
}

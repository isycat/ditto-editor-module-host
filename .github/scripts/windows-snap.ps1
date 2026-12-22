# Windows' own arranging of windows (a double-click on a window's top or bottom border stretches it to the screen's
# height), on for everyone's Windows and off on a runner's: turned on for the session, saying what it was.
$ErrorActionPreference = 'Stop'
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class Settings {
    [DllImport("user32.dll", SetLastError = true)] public static extern bool SystemParametersInfoW(uint action, uint value, ref int read, uint flags);
    [DllImport("user32.dll", SetLastError = true, EntryPoint = "SystemParametersInfoW")] public static extern bool Set(uint action, IntPtr value, IntPtr pointer, uint flags);
    public static int Read(uint action) { int read = 0; if (!SystemParametersInfoW(action, 0, ref read, 0)) throw new System.ComponentModel.Win32Exception(); return read; }
}
'@
foreach ($setting in @(@('arranging', 0x82, 0x83), @('snap sizing', 0x8E, 0x8F))) {
    $was = [Settings]::Read($setting[1])
    $set = [Settings]::Set($setting[2], [IntPtr]1, [IntPtr]::Zero, 3)
    $byPointer = $false
    if ([Settings]::Read($setting[1]) -eq 0) { $byPointer = [Settings]::Set($setting[2], [IntPtr]::Zero, [IntPtr]1, 3) }
    Write-Output "$($setting[0]): was $was, is $([Settings]::Read($setting[1])) (by value $set, by pointer $byPointer)"
}

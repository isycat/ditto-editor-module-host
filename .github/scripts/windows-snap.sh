#!/usr/bin/env bash
# Windows' own arranging of windows (a double-click on a window's top or bottom border stretches it to the screen's
# height), on for everyone's Windows and off on a runner's: turned on for the session, saying what it was.
set -euo pipefail
powershell.exe -NoProfile -Command '
Add-Type -Namespace Native -Name User -MemberDefinition "[DllImport(\"user32.dll\", SetLastError = true)] public static extern bool SystemParametersInfoW(uint action, uint value, ref int read, uint flags); [DllImport(\"user32.dll\", SetLastError = true, EntryPoint = \"SystemParametersInfoW\")] public static extern bool Set(uint action, uint value, IntPtr pointer, uint flags);"
foreach ($setting in @(@("arranging", 0x82, 0x83), @("snap sizing", 0x8E, 0x8F))) {
    $was = 0
    [void][Native.User]::SystemParametersInfoW($setting[1], 0, [ref]$was, 0)
    [void][Native.User]::Set($setting[2], 1, [IntPtr]::Zero, 3)
    $is = 0
    [void][Native.User]::SystemParametersInfoW($setting[1], 0, [ref]$is, 0)
    Write-Output "$($setting[0]): was $was, is $is"
}'

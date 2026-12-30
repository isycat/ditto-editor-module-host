# The runner's display at 1920x1080 and 150%, as many a laptop's, for tests of what is only pixels wide, or at the scaling
# asked for by -Percent. Windows has no
# public call for the scaling; this is the one its own Settings make (DisplayConfigSetDeviceInfo, type -4), which takes the
# steps from the recommended scaling. What came of it is printed, and the script fails where it is not the one asked for.
param([int]$Percent = 150)
$ErrorActionPreference = 'Stop'
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class Scaling {
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct DEVMODE {
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string name;
        public ushort spec, driver, size, extra; public uint fields; public int x, y; public uint orientation, fixedOutput;
        public short color, duplex, yres, ttoption, collate;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string form;
        public ushort logpixels; public uint bits, width, height, flags, frequency, icmMethod, icmIntent, media, dither, r1, r2, panWidth, panHeight;
    }
    [StructLayout(LayoutKind.Sequential)] struct Header { public int type, size; public uint low; public int high; public uint id; }
    [StructLayout(LayoutKind.Sequential)] struct GetScale { public Header header; public int least, current, most; }
    [StructLayout(LayoutKind.Sequential)] struct SetScale { public Header header; public int steps; }
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern bool EnumDisplaySettingsW(string device, int mode, ref DEVMODE m);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int ChangeDisplaySettingsW(ref DEVMODE m, uint flags);
    [DllImport("user32.dll")] static extern int GetDisplayConfigBufferSizes(uint flags, out uint paths, out uint modes);
    [DllImport("user32.dll")] static extern int QueryDisplayConfig(uint flags, ref uint paths, byte[] path, ref uint modes, byte[] mode, IntPtr topology);
    [DllImport("user32.dll")] static extern int DisplayConfigGetDeviceInfo(ref GetScale info);
    [DllImport("user32.dll")] static extern int DisplayConfigSetDeviceInfo(ref SetScale info);
    [DllImport("user32.dll")] static extern IntPtr SetThreadDpiAwarenessContext(IntPtr context);
    [DllImport("user32.dll")] static extern IntPtr MonitorFromPoint(long point, uint flags);
    [DllImport("shcore.dll")] static extern int GetDpiForMonitor(IntPtr monitor, int type, out uint x, out uint y);
    static readonly int[] Scales = { 100, 125, 150, 175, 200, 225, 250, 300, 350, 400, 450, 500 };

    public static uint Dpi() {
        SetThreadDpiAwarenessContext((IntPtr)(-4));
        uint x, y;
        GetDpiForMonitor(MonitorFromPoint(0, 1), 0, out x, out y);
        return x;
    }

    public static string Set(uint width, uint height, int percent) {
        var m = new DEVMODE(); m.size = (ushort)Marshal.SizeOf(typeof(DEVMODE));
        EnumDisplaySettingsW(null, -1, ref m);
        m.width = width; m.height = height; m.fields = 0x80000 | 0x100000;
        int sized = ChangeDisplaySettingsW(ref m, 0);
        uint paths, modes;
        GetDisplayConfigBufferSizes(2, out paths, out modes);
        // DISPLAYCONFIG_PATH_INFO is 72 bytes, its source's adapter and id first; DISPLAYCONFIG_MODE_INFO is 64.
        var path = new byte[72 * paths]; var mode = new byte[64 * modes];
        int asked = QueryDisplayConfig(2, ref paths, path, ref modes, mode, IntPtr.Zero);
        var get = new GetScale();
        get.header.type = -3; get.header.size = Marshal.SizeOf(typeof(GetScale));
        get.header.low = BitConverter.ToUInt32(path, 0); get.header.high = BitConverter.ToInt32(path, 4); get.header.id = BitConverter.ToUInt32(path, 8);
        int got = DisplayConfigGetDeviceInfo(ref get);
        var set = new SetScale(); set.header = get.header; set.header.type = -4; set.header.size = Marshal.SizeOf(typeof(SetScale));
        set.steps = Array.IndexOf(Scales, percent) + get.least;
        int done = DisplayConfigSetDeviceInfo(ref set);
        return "size " + sized + ", paths " + paths + " (" + asked + "), scaling " + get.least + ".." + get.most + " now " + get.current + " (" + got + "), asked for step " + set.steps + " (" + done + ")";
    }
}
'@
Write-Output ([Scaling]::Set(1920, 1080, $Percent))
Start-Sleep -Seconds 2
$dpi = [Scaling]::Dpi()
Write-Output "the display has $dpi dots per inch"
if ($dpi -ne 96 * $Percent / 100) { exit 1 }

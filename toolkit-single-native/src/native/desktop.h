// The toolkit's private desktops on Windows (single.c and desktop.c share this). A run off the screen (an agent's, a
// check's, a test's) runs on a desktop of its own in the session's window station: Windows composes and draws its
// windows there as on any desktop, OpenGL and Vulkan among them, so captures read them, but no one sees that desktop
// and it takes no input, so nothing the run opens shows on, or takes focus from, the screen of whoever uses the
// machine. A desktop is a process's from its start (STARTUPINFOW.lpDesktop), so the program starting the run makes it.
// The run learns it is on one by its name, which starts with "toolkit-" (toolkit.ui.OffScreen).

#ifndef TOOLKIT_DESKTOP_H
#define TOOLKIT_DESKTOP_H

#include <windows.h>
#include <wchar.h>

// Room for a private desktop's full name, as STARTUPINFOW.lpDesktop takes it.
#define DESKTOP_NAME_ROOM 96

// Makes a desktop no other has the name of, and writes its full name ("WinSta0\toolkit-<process>-<ticks>") into
// [name], which holds DESKTOP_NAME_ROOM characters. The desktop lasts until the handle returned is closed and nothing
// runs on it; NULL where Windows made none.
static HDESK privateDesktop(wchar_t *name) {
    // CreateDesktopW opens a desktop that already has the name: the process and the moment make it one no other has.
    _snwprintf(name, DESKTOP_NAME_ROOM, L"WinSta0\\toolkit-%lu-%llu", GetCurrentProcessId(), (unsigned long long)GetTickCount64());
    name[DESKTOP_NAME_ROOM - 1] = 0;
    return CreateDesktopW(name + 8, NULL, NULL, 0, GENERIC_ALL, NULL);
}

#endif

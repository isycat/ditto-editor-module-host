// The private desktop program (built as <product>-desktop, moonshine-desktop for moonshine): runs a program on a private desktop of its own (desktop.h) and ends with its exit code, its
// standard handles and working directory this program's. For what starts a run off the screen and has no launcher of its
// own to start it there (the single-file launcher does): an app started on the person's desktop, which starts again through it
// (toolkit.ui.host.PrivateDesktop), and a build whose tasks open windows on Windows, which runs whole through it
// (`moonshine-desktop gradlew.bat --no-daemon <tasks>`, docs/process.md), as its forked JVMs then start on its desktop: Gradle
// forks a test's JVM from the Java it names alone, so no program can stand between them.
//
//   <product>-desktop <program> <arguments>...
//   TOOLKIT_DESKTOP_PROGRAM=<program> <product>-desktop <arguments>...
//
// The second form is for a tool that takes a program's path alone: the variable names the program, every argument is
// its own, and the variable is not passed on.

#define WIN32_LEAN_AND_MEAN
#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <wchar.h>
#include "desktop.h"

#define PROGRAM_VARIABLE L"TOOLKIT_DESKTOP_PROGRAM"

static int fail(const wchar_t *what) {
    fwprintf(stderr, L"private desktop: %ls (Windows error %lu)\n", what, GetLastError());
    return 70;
}

// The command line past its first argument, as Windows splits one: quoted, to its closing quote; else to a space or tab.
static const wchar_t *pastFirst(const wchar_t *line) {
    const wchar_t *c = line;
    if (*c == L'"') {
        c++;
        while (*c && *c != L'"') c++;
        if (*c) c++;
    } else {
        while (*c && *c != L' ' && *c != L'\t') c++;
    }
    while (*c == L' ' || *c == L'\t') c++;
    return c;
}

int wmain(int argc, wchar_t **argv) {
    const wchar_t *rest = pastFirst(GetCommandLineW());
    wchar_t *program = NULL;
    wchar_t *command;
    DWORD named = GetEnvironmentVariableW(PROGRAM_VARIABLE, NULL, 0);
    if (named > 1) {
        program = (wchar_t *)calloc(named, sizeof(wchar_t));
        if (program == NULL || GetEnvironmentVariableW(PROGRAM_VARIABLE, program, named) != named - 1) return fail(L"could not read " PROGRAM_VARIABLE);
        SetEnvironmentVariableW(PROGRAM_VARIABLE, NULL);
        size_t length = wcslen(program) + wcslen(rest) + 4;
        command = (wchar_t *)calloc(length, sizeof(wchar_t));
        if (command == NULL) return fail(L"ran out of memory");
        _snwprintf(command, length, L"\"%ls\"%ls%ls", program, *rest ? L" " : L"", rest);
        command[length - 1] = 0;
    } else {
        if (argc < 2) {
            fwprintf(stderr, L"usage: %ls <program> <arguments>...\n", argv[0]);
            return 64;
        }
        // The program and its arguments as they came, searched for on the PATH as a command line is.
        command = _wcsdup(rest);
        if (command == NULL) return fail(L"ran out of memory");
    }
    wchar_t name[DESKTOP_NAME_ROOM];
    HDESK desktop = privateDesktop(name);
    if (desktop == NULL) return fail(L"could not make a private desktop");
    STARTUPINFOW startup;
    GetStartupInfoW(&startup);
    startup.cb = sizeof(startup);
    startup.lpReserved = NULL;
    startup.lpDesktop = name;
    startup.cbReserved2 = 0;
    startup.lpReserved2 = NULL;
    startup.dwFlags |= STARTF_USESTDHANDLES;
    startup.hStdInput = GetStdHandle(STD_INPUT_HANDLE);
    startup.hStdOutput = GetStdHandle(STD_OUTPUT_HANDLE);
    startup.hStdError = GetStdHandle(STD_ERROR_HANDLE);
    PROCESS_INFORMATION started;
    // Started held and put in a job that ends it with this program, so stopping this program (a build cancelled) stops it.
    if (!CreateProcessW(program, command, NULL, NULL, TRUE, CREATE_SUSPENDED, NULL, NULL, &startup, &started)) {
        CloseDesktop(desktop);
        return fail(L"could not start the program");
    }
    HANDLE job = CreateJobObjectW(NULL, NULL);
    if (job != NULL) {
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits = {0};
        // Only the program itself: what it starts in turn is its own, as the single-file launcher's apps' are.
        limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE | JOB_OBJECT_LIMIT_SILENT_BREAKAWAY_OK;
        if (SetInformationJobObject(job, JobObjectExtendedLimitInformation, &limits, sizeof(limits))) AssignProcessToJobObject(job, started.hProcess);
    }
    ResumeThread(started.hThread);
    CloseHandle(started.hThread);
    WaitForSingleObject(started.hProcess, INFINITE);
    DWORD code = 70;
    GetExitCodeProcess(started.hProcess, &code);
    CloseHandle(started.hProcess);
    CloseDesktop(desktop);
    return (int)code;
}

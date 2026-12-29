/*
 * Writes a minidump of a process that crashed, from a process of its own (crash.c starts it and waits, with a limit). The
 * crashed process never writes one itself: MiniDumpWriteDump suspends every thread of the process and allocates meanwhile, so
 * it waits for good for a heap lock that one of them holds.
 *
 * What is dumped is a snapshot (PssCaptureSnapshot): Windows clones the process's memory, copied only where either writes, and
 * notes its threads. The crashed process is not held while its dump is written, so its own wait can end, and one that is ended
 * half way leaves no thread of it suspended.
 *
 * Two kinds of program hold this: toolkit-dump.exe for a JVM (TOOLKIT_DUMP_PROGRAM), beside its crash handler's library, and
 * what runs a Kotlin/Native program, itself or the single-file launcher its library runs in, which starts again with
 * TOOLKIT_DUMP_WORD and never gets to its main.
 */
#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <dbghelp.h>
#include <stdint.h>
#include <stdlib.h>
#include <wchar.h>
#include "dump.h"

/* Windows 8.1's snapshots (processsnapshot.h, which not every toolchain has). */
#define SNAPSHOT_MEMORY 0x00000001
#define SNAPSHOT_THREADS 0x00000080
#define SNAPSHOT_THREAD_CONTEXT 0x00000100
#define SNAPSHOT_THREAD_CONTEXT_EXTENDED 0x00000200
#define SNAPSHOT_BREAKAWAY_OPTIONAL 0x04000000
#define SNAPSHOT_BREAKAWAY 0x08000000
#define SNAPSHOT_OWN_ALLOCATIONS 0x20000000
#define SNAPSHOT_RELEASE_SECTION 0x80000000
/* MINIDUMP_CALLBACK_TYPE's, by number for the same reason. */
#define ASKS_WHETHER_SNAPSHOT 16
#define ASKS_WHETHER_CANCELLED 6
#define ASKS_AFTER_UNREAD_MEMORY 14

typedef DWORD(WINAPI *CaptureSnapshotFn)(HANDLE, DWORD, DWORD, HANDLE *);
typedef DWORD(WINAPI *FreeSnapshotFn)(HANDLE, HANDLE);
typedef BOOL(WINAPI *WriteDumpFn)(HANDLE, DWORD, HANDLE, MINIDUMP_TYPE, PMINIDUMP_EXCEPTION_INFORMATION, PMINIDUMP_USER_STREAM_INFORMATION, PMINIDUMP_CALLBACK_INFORMATION);

static BOOL CALLBACK answer(PVOID unused, PMINIDUMP_CALLBACK_INPUT asked, PMINIDUMP_CALLBACK_OUTPUT answered) {
    (void)unused;
    switch ((int)asked->CallbackType) {
    case ASKS_WHETHER_SNAPSHOT: answered->Status = S_FALSE; break; /* it is one */
    case ASKS_AFTER_UNREAD_MEMORY: answered->Status = S_OK; break; /* left out, and on */
    case ASKS_WHETHER_CANCELLED: answered->Cancel = FALSE; answered->CheckCancel = FALSE; break;
    default: break;
    }
    return TRUE;
}

/* Dumps what [asked] names (dump.h) into its file. Returns the process's exit code: 0, or the system's error. */
static DWORD dumpAsked(const wchar_t *asked) {
    wchar_t *next;
    DWORD id = wcstoul(asked, &next, 10);
    DWORD thread = wcstoul(next, &next, 10);
    uint64_t pointers = _wcstoui64(next, &next, 16);
    while (*next == L' ') next++;
    if (id == 0 || *next++ != L'"') return ERROR_INVALID_PARAMETER;
    static wchar_t path[32768];
    size_t length = 0;
    while (next[length] != 0 && next[length] != L'"' && length < 32767) length++;
    wmemcpy(path, next, length);

    HMODULE kernel = GetModuleHandleW(L"kernel32.dll");
    CaptureSnapshotFn capture = (CaptureSnapshotFn)(void *)GetProcAddress(kernel, "PssCaptureSnapshot");
    FreeSnapshotFn release = (FreeSnapshotFn)(void *)GetProcAddress(kernel, "PssFreeSnapshot");
    HMODULE dbghelp = LoadLibraryExW(L"dbghelp.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    WriteDumpFn write = dbghelp == NULL ? NULL : (WriteDumpFn)(void *)GetProcAddress(dbghelp, "MiniDumpWriteDump");
    if (capture == NULL || release == NULL || write == NULL) return ERROR_PROC_NOT_FOUND;

    HANDLE process = OpenProcess(PROCESS_ALL_ACCESS, FALSE, id);
    if (process == NULL) return GetLastError();
    HANDLE snapshot = NULL;
    DWORD failed = ERROR_PARTIAL_COPY;
    /* The process runs on as its memory is cloned: a page that goes meanwhile ends the clone, and the next one is right. */
    for (int tried = 0; tried < 10 && failed == ERROR_PARTIAL_COPY; tried++) {
        failed = capture(process, SNAPSHOT_MEMORY | SNAPSHOT_THREADS | SNAPSHOT_THREAD_CONTEXT | SNAPSHOT_THREAD_CONTEXT_EXTENDED |
            SNAPSHOT_BREAKAWAY | SNAPSHOT_BREAKAWAY_OPTIONAL | SNAPSHOT_OWN_ALLOCATIONS | SNAPSHOT_RELEASE_SECTION, CONTEXT_ALL, &snapshot);
    }
    if (failed != ERROR_SUCCESS) return failed;

    HANDLE file = CreateFileW(path, GENERIC_READ | GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file != INVALID_HANDLE_VALUE) {
        /* The exception is read here: MiniDumpWriteDump reads another process's (ClientPointers) from no snapshot. */
        static EXCEPTION_RECORD record;
        static CONTEXT context;
        EXCEPTION_POINTERS there, here = {&record, &context};
        BOOL known = ReadProcessMemory(process, (LPCVOID)(ULONG_PTR)pointers, &there, sizeof there, NULL) &&
            ReadProcessMemory(process, there.ExceptionRecord, &record, sizeof record, NULL) &&
            ReadProcessMemory(process, there.ContextRecord, &context, sizeof context, NULL);
        MINIDUMP_EXCEPTION_INFORMATION exception = {thread, &here, FALSE};
        MINIDUMP_CALLBACK_INFORMATION callback = {answer, NULL};
        /* Of a snapshot Windows writes neither MiniDumpWithProcessThreadData nor MiniDumpWithFullMemoryInfo: either fails the whole dump. */
        MINIDUMP_TYPE type = (MINIDUMP_TYPE)(MiniDumpWithThreadInfo | MiniDumpWithUnloadedModules | MiniDumpWithIndirectlyReferencedMemory);
        if (!write(snapshot, id, file, type, known ? &exception : NULL, NULL, &callback)) {
            failed = GetLastError();
            if (failed == ERROR_SUCCESS) failed = ERROR_GEN_FAILURE;
        }
        CloseHandle(file);
        if (failed != ERROR_SUCCESS) DeleteFileW(path);
    } else {
        failed = GetLastError();
    }
    release(GetCurrentProcess(), snapshot);
    return failed;
}

/* The arguments of [line], a command line whose program is in quotes, as crash.c writes it; NULL where it is not. */
static const wchar_t *argumentsOf(const wchar_t *line) {
    if (*line != L'"') return NULL;
    const wchar_t *end = wcschr(line + 1, L'"');
    if (end == NULL) return NULL;
    for (end++; *end == L' '; end++) {}
    return end;
}

#if defined(TOOLKIT_DUMP_PROGRAM)

int wmain(void) {
    const wchar_t *arguments = argumentsOf(GetCommandLineW());
    return (int)(arguments == NULL ? ERROR_INVALID_PARAMETER : dumpAsked(arguments));
}

#else

int toolkit_dump_linked(void) { return 1; }

/* Before the program's own start: one started to write a dump does that and ends. */
__attribute__((constructor)) static void dumpInstead(void) {
    const wchar_t *arguments = argumentsOf(GetCommandLineW());
    size_t length = wcslen(TOOLKIT_DUMP_WORD);
    if (arguments == NULL || wcsncmp(arguments, TOOLKIT_DUMP_WORD, length) != 0 || arguments[length] != L' ') return;
    TerminateProcess(GetCurrentProcess(), dumpAsked(arguments + length));
}

#endif
#endif

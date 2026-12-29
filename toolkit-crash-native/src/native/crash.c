/*
 * The native crash handler: in the process, with no tool or system setting outside it. One code for both kinds of
 * program on the toolkit: a JVM's, where it is a library loaded through JNI (built with TOOLKIT_CRASH_JNI, which adds the
 * Java threads' stacks), and a Kotlin/Native program's, which links it in and calls crash.h's functions.
 *
 * A thread of its own, started at install (and, in a JVM, attached to it), waits for a crash. The thread that crashes hands it
 * the exception and waits; it writes the report (what happened, where, every thread's native stack, the breadcrumbs
 * the program keeps, the loaded and unloaded modules), then asks Java for every Java thread's stack, each within a time
 * limit, so a JVM that cannot answer still leaves the native report behind.
 *
 * It never writes a minidump of its own process: Windows' MiniDumpWriteDump suspends every other thread for as long as it
 * runs and allocates meanwhile, so where one of them stands inside the heap, which holds its lock, it waits for that lock and
 * the whole process stands still for good, the thread that would have given up waiting too. After a crash's report another
 * process writes one (dump.c), of a snapshot, and is waited for with a limit. A report of a program that goes on has none.
 *
 * Which exceptions are crashes: the JVM raises access violations of its own on purpose (null checks, safepoint polls,
 * stack banging) and handles them, so the handler acts first only on an exception that no handler can recover, a
 * jump to memory that holds no code (a call through a null or freed function pointer); every other exception is
 * reported only once nothing else handled it (Windows' unhandled exception filter), or, on Linux and macOS, once the
 * JVM's own handler has given up and aborts. Everything the JVM handles itself it reports in its hs_err file, which the next
 * launch gathers beside the rest. A native program has no JVM behind the handler: there every crash signal is reported
 * first, then passed on to the handler that was there before, or to its default, which ends the process.
 */
#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <dbghelp.h>
#include <tlhelp32.h>
#include <signal.h>
#else
#define _GNU_SOURCE
#if defined(__APPLE__)
#define _DARWIN_C_SOURCE
#include <mach/mach.h>
#include <mach-o/dyld.h>
#include <mach-o/loader.h>
#include <mach-o/nlist.h>
#include <sys/ucontext.h>
#else
#include <elf.h>
#include <gnu/libc-version.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#endif
#include <dlfcn.h>
#include <execinfo.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <time.h>
#if !defined(__APPLE__)
#include <ucontext.h>
#endif
#include <unistd.h>
#endif
#if defined(TOOLKIT_CRASH_JNI)
#include <jni.h>
#endif
#include "crash.h"
#include "dump.h"
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* How long the crashing thread waits for the native report, and then for the Java threads' stacks. */
#define NATIVE_WAIT_MS 60000
#define JAVA_WAIT_MS 5000
/* How long a report asked for waits for the one before it. */
#define SLOT_WAIT_MS 5000
/* How long the process that writes the minidump may take, and how much longer the crashing thread waits for it to be started and ended. */
#define DUMP_WAIT_MS 20000
#define DUMP_START_MS 5000
#define MAX_FRAMES 96

/* ---- The breadcrumbs: records the program writes as it runs (CrashContext.kt keeps the same layout). ---- */

#define CONTEXT_HEADER 64
#define RECORD_HEADER 8
#define RECORD_NAME 56

/* Where the breadcrumbs are: their file while the run lasts, memory once it has ended cleanly (retarget). */
static const uint8_t *volatile contextNow;
static uint32_t contextRecordSize;
static uint32_t contextRecords;

/* ---- A report file, written through a buffer. ---- */

typedef struct {
#if defined(_WIN32)
    HANDLE file;
#else
    int file;
#endif
    size_t used;
    char buffer[16384];
} Out;

static void flush(Out *out) {
    if (out->used == 0) return;
#if defined(_WIN32)
    DWORD written;
    if (out->file != INVALID_HANDLE_VALUE) WriteFile(out->file, out->buffer, (DWORD)out->used, &written, NULL);
#else
    size_t at = 0;
    while (out->file >= 0 && at < out->used) {
        ssize_t n = write(out->file, out->buffer + at, out->used - at);
        if (n <= 0) break;
        at += (size_t)n;
    }
#endif
    out->used = 0;
}

static void put(Out *out, const char *text, size_t length) {
    while (length > 0) {
        if (out->used == sizeof out->buffer) flush(out);
        size_t n = sizeof out->buffer - out->used;
        if (n > length) n = length;
        memcpy(out->buffer + out->used, text, n);
        out->used += n;
        text += n;
        length -= n;
    }
}

static void say(Out *out, const char *format, ...) {
    char line[2048];
    va_list arguments;
    va_start(arguments, format);
    int n = vsnprintf(line, sizeof line, format, arguments);
    va_end(arguments);
    if (n < 0) return;
    put(out, line, (size_t)n < sizeof line ? (size_t)n : sizeof line - 1);
}

/* The breadcrumbs, each kind in the order it was first written, each kind's lines oldest first. */
static void writeContext(Out *out) {
    const uint8_t *context = contextNow;
    if (context == NULL || contextRecords == 0) return;
    static uint16_t order[4096];
    static uint16_t kind[4096];
    uint32_t n = 0;
    for (uint32_t i = 0; i < contextRecords && n < 4096; i++) {
        const uint8_t *record = context + CONTEXT_HEADER + (size_t)i * contextRecordSize;
        uint32_t sequence;
        memcpy(&sequence, record, 4);
        if (sequence == 0) continue;
        uint16_t first = (uint16_t)i;
        for (uint32_t j = 0; j < i; j++) {
            if (memcmp(context + CONTEXT_HEADER + (size_t)j * contextRecordSize + RECORD_HEADER, record + RECORD_HEADER, RECORD_NAME) == 0) {
                first = (uint16_t)j;
                break;
            }
        }
        order[n] = (uint16_t)i;
        kind[n] = first;
        n++;
    }
    /* Insertion sort by (kind, sequence): a few hundred records at most. */
    for (uint32_t i = 1; i < n; i++) {
        uint16_t o = order[i], k = kind[i];
        uint32_t s;
        memcpy(&s, context + CONTEXT_HEADER + (size_t)o * contextRecordSize, 4);
        uint32_t j = i;
        while (j > 0) {
            uint32_t t;
            memcpy(&t, context + CONTEXT_HEADER + (size_t)order[j - 1] * contextRecordSize, 4);
            if (kind[j - 1] < k || (kind[j - 1] == k && t <= s)) break;
            order[j] = order[j - 1];
            kind[j] = kind[j - 1];
            j--;
        }
        order[j] = o;
        kind[j] = k;
    }
    say(out, "\nWhat the program was doing (its breadcrumbs, oldest first):\n");
    int last = -1;
    for (uint32_t i = 0; i < n; i++) {
        const uint8_t *record = context + CONTEXT_HEADER + (size_t)order[i] * contextRecordSize;
        uint16_t length;
        memcpy(&length, record + 4, 2);
        if (length > contextRecordSize - RECORD_HEADER - RECORD_NAME) length = (uint16_t)(contextRecordSize - RECORD_HEADER - RECORD_NAME);
        if (kind[i] != last) {
            char name[RECORD_NAME + 1];
            memcpy(name, record + RECORD_HEADER, RECORD_NAME);
            name[RECORD_NAME] = 0;
            say(out, "  %s:\n", name);
            last = kind[i];
        }
        put(out, "    ", 4);
        put(out, (const char *)record + RECORD_HEADER + RECORD_NAME, length);
        put(out, "\n", 1);
    }
}

/* What a library said before it ended the process (toolkit_crash_abort); empty where none did. */
static char abortReason[1024];

/* Ends the process for a library that means to end it itself: said here first, as an end of its own passes every handler on Windows (__fastfail). */
static void abortSaying(const char *reason) {
    snprintf(abortReason, sizeof abortReason, "%s", reason != NULL && reason[0] != 0 ? reason : "no reason given");
    abort();
}

/* Where the reports go and the program's name, as install was given them. */
static char directory[4096];
static char appName[256];
/* Where a crash is said in one line too, and where its report is said to be (toolkit_crash_tell); empty where nowhere. */
static char tellFile[4096];
static char tellReports[4096];

/*
 * Whether a runtime behind the handler handles faults of its own and says so when it cannot (the JVM, which raises
 * access violations on purpose and aborts on one it did not mean): then only what nothing can recover is reported first.
 */
static int runtimeHandlesFaults;

#if defined(TOOLKIT_CRASH_JNI)
/* ---- The JVM, for the Java threads' stacks. ---- */

static JavaVM *vm;
static jclass handlerClass;
static jmethodID javaThreadsMethod;
/* The reporter thread's own, attached to the JVM as it starts. */
static JNIEnv *reporterEnv;

static void attachReporter(void) {
    JavaVMAttachArgs attach = {JNI_VERSION_1_8, "crash reporter", NULL};
    if (vm != NULL && (*vm)->AttachCurrentThreadAsDaemon(vm, (void **)&reporterEnv, &attach) != JNI_OK) reporterEnv = NULL;
}

/* Asks Java to write every Java thread's stack into [target], from the reporting thread, attached as a daemon. */
static void writeJavaThreads(const char *target) {
    JNIEnv *env = reporterEnv;
    if (env == NULL || javaThreadsMethod == NULL) return;
    jstring path = (*env)->NewStringUTF(env, target);
    if (path == NULL) {
        (*env)->ExceptionClear(env);
        return;
    }
    (*env)->CallStaticVoidMethod(env, handlerClass, javaThreadsMethod, path);
    (*env)->ExceptionClear(env);
    (*env)->DeleteLocalRef(env, path);
}
#define JAVA_THREADS_NOTE "java-threads.txt (every Java thread's stack), "
#else
/* A native program has no Java threads. */
static void attachReporter(void) {}
static void writeJavaThreads(const char *target) { (void)target; }
#define JAVA_THREADS_NOTE ""
#endif

static void stamp(char *text, size_t size) {
#if defined(_WIN32)
    SYSTEMTIME t;
    GetLocalTime(&t);
    snprintf(text, size, "%04d-%02d-%02d %02d:%02d:%02d", t.wYear, t.wMonth, t.wDay, t.wHour, t.wMinute, t.wSecond);
#else
    time_t now = time(NULL);
    struct tm t;
    localtime_r(&now, &t);
    strftime(text, size, "%Y-%m-%d %H:%M:%S", &t);
#endif
}

/* The time as a log's lines say it (LogFile): `2026-12-08 14:03:07.250`. */
static void logStamp(char *text, size_t size) {
#if defined(_WIN32)
    SYSTEMTIME t;
    GetLocalTime(&t);
    snprintf(text, size, "%04d-%02d-%02d %02d:%02d:%02d.%03d", t.wYear, t.wMonth, t.wDay, t.wHour, t.wMinute, t.wSecond, t.wMilliseconds);
#else
    struct timespec now;
    clock_gettime(CLOCK_REALTIME, &now);
    struct tm t;
    localtime_r(&now.tv_sec, &t);
    size_t n = strftime(text, size, "%Y-%m-%d %H:%M:%S", &t);
    if (n > 0) snprintf(text + n, size - n, ".%03ld", (long)(now.tv_nsec / 1000000));
#endif
}

#if defined(_WIN32)

/* ======================================== Windows ======================================== */

typedef BOOL(WINAPI *SymInitializeFn)(HANDLE, PCSTR, BOOL);
typedef DWORD(WINAPI *SymSetOptionsFn)(DWORD);
typedef BOOL(WINAPI *SymFromAddrFn)(HANDLE, DWORD64, PDWORD64, PSYMBOL_INFO);
typedef BOOL(WINAPI *SymRefreshModuleListFn)(HANDLE);
typedef BOOL(WINAPI *StackWalk64Fn)(DWORD, HANDLE, HANDLE, LPSTACKFRAME64, PVOID, PREAD_PROCESS_MEMORY_ROUTINE64, PFUNCTION_TABLE_ACCESS_ROUTINE64, PGET_MODULE_BASE_ROUTINE64, PTRANSLATE_ADDRESS_ROUTINE64);
typedef HRESULT(WINAPI *GetThreadDescriptionFn)(HANDLE, PWSTR *);

typedef struct {
    ULONG_PTR base;
    SIZE_T size;
    ULONG sequence;
    ULONG timestamp;
    ULONG checksum;
    WCHAR name[32];
    ULONG version[2];
} UnloadEvent;
typedef void(WINAPI *RtlGetUnloadEventTraceExFn)(PULONG *, PULONG *, PVOID *);

static SymInitializeFn symInitialize;
static SymSetOptionsFn symSetOptions;
static SymFromAddrFn symFromAddr;
static SymRefreshModuleListFn symRefreshModuleList;
/*
 * The process as the handler's own symbol session knows it: a handle of its own to this process, not the pseudo-handle
 * GetCurrentProcess() gives, since dbghelp keeps a session per handle and the JVM's own (its hs_err decoder) may hold
 * the pseudo-handle's already, where a second SymInitialize fails and our module would have no symbols.
 */
static HANDLE symbols;
static int symbolsReady;
static StackWalk64Fn stackWalk64;
static PFUNCTION_TABLE_ACCESS_ROUTINE64 symFunctionTableAccess64;
static PGET_MODULE_BASE_ROUTINE64 symGetModuleBase64;
static GetThreadDescriptionFn getThreadDescription;
static RtlGetUnloadEventTraceExFn rtlGetUnloadEventTraceEx;

static HANDLE crashEvent, nativeDone, javaDone, dumpDone;
static volatile LONG state; /* 0 idle, 1 a report asked for, 2 crashed */
static DWORD crashThread, reporterThread;
/* The crash as the crashing thread saw it, copied: the reporter may still read it after a timed-out wait returns. */
static EXCEPTION_RECORD crashRecord;
static CONTEXT crashContext;
static EXCEPTION_POINTERS crashCopy;
/* Set while no report is being written: a crash during a report asked for waits on it, then is reported itself. */
static HANDLE idle;
static EXCEPTION_POINTERS *crashPointers;
static const char *crashHow;
static char requestDirectory[4096];
static char requestReason[1024];
static LPTOP_LEVEL_EXCEPTION_FILTER previousFilter;

static HANDLE create(const char *path) {
    WCHAR wide[4200];
    if (!MultiByteToWideChar(CP_UTF8, 0, path, -1, wide, 4200)) return INVALID_HANDLE_VALUE;
    return CreateFileW(wide, GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
}

/* [path] opened to be written at its end, where it is there already; INVALID_HANDLE_VALUE where it is not. */
static HANDLE appendTo(const char *path) {
    WCHAR wide[4200];
    if (!MultiByteToWideChar(CP_UTF8, 0, path, -1, wide, 4200)) return INVALID_HANDLE_VALUE;
    return CreateFileW(wide, FILE_APPEND_DATA, FILE_SHARE_READ, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
}

static int executable(const void *address) {
    MEMORY_BASIC_INFORMATION m;
    if (!VirtualQuery(address, &m, sizeof m) || m.State != MEM_COMMIT || (m.Protect & (PAGE_GUARD | PAGE_NOACCESS))) return 0;
    DWORD p = m.Protect & 0xff;
    return p == PAGE_EXECUTE || p == PAGE_EXECUTE_READ || p == PAGE_EXECUTE_READWRITE || p == PAGE_EXECUTE_WRITECOPY;
}

static int readPointer(DWORD64 address, DWORD64 *value) {
    SIZE_T read = 0;
    return ReadProcessMemory(GetCurrentProcess(), (LPCVOID)(ULONG_PTR)address, value, sizeof *value, &read) && read == sizeof *value;
}

static const char *exceptionName(DWORD code) {
    switch (code) {
    case EXCEPTION_ACCESS_VIOLATION: return "access violation";
    case EXCEPTION_ARRAY_BOUNDS_EXCEEDED: return "array bounds exceeded";
    case EXCEPTION_DATATYPE_MISALIGNMENT: return "misaligned data";
    case EXCEPTION_FLT_DIVIDE_BY_ZERO: return "float divided by zero";
    case EXCEPTION_ILLEGAL_INSTRUCTION: return "illegal instruction";
    case EXCEPTION_IN_PAGE_ERROR: return "page could not be read in";
    case EXCEPTION_INT_DIVIDE_BY_ZERO: return "integer divided by zero";
    case EXCEPTION_PRIV_INSTRUCTION: return "privileged instruction";
    case EXCEPTION_STACK_OVERFLOW: return "stack overflow";
    case EXCEPTION_BREAKPOINT: return "breakpoint";
    case 0xC0000374: return "heap corruption";
    case 0xC0000409: return "stack buffer overrun";
    case 0xE06D7363: return "C++ exception";
    case STATUS_FATAL_APP_EXIT: return "abort()";
    default: return "exception";
    }
}

/* The module [address] is in, its file name and the offset in it; 0 if none holds it. */
static int moduleOf(DWORD64 address, char *name, size_t size, DWORD64 *offset) {
    HMODULE module;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCWSTR)(ULONG_PTR)address, &module)) return 0;
    WCHAR path[MAX_PATH];
    DWORD n = GetModuleFileNameW(module, path, MAX_PATH);
    if (n == 0) return 0;
    WCHAR *base = path + n;
    while (base > path && base[-1] != L'\\' && base[-1] != L'/') base--;
    WideCharToMultiByte(CP_UTF8, 0, base, -1, name, (int)size, NULL, NULL);
    *offset = address - (DWORD64)(ULONG_PTR)module;
    return 1;
}

/*
 * The loader's record of the modules it unloaded, the last 64: what it gives is the address of its own pointer to the
 * array, read through. Null where there is none or it does not read as one.
 */
static const char *unloadEvents(PULONG *elementSize, PULONG *elementCount) {
    if (rtlGetUnloadEventTraceEx == NULL) return NULL;
    PVOID at = NULL;
    *elementSize = *elementCount = NULL;
    rtlGetUnloadEventTraceEx(elementSize, elementCount, &at);
    DWORD64 events;
    if (at == NULL || *elementSize == NULL || *elementCount == NULL || !readPointer((DWORD64)(ULONG_PTR)at, &events) || events == 0) return NULL;
    if (**elementSize < sizeof(UnloadEvent) || **elementCount > 1024) return NULL;
    return (const char *)(ULONG_PTR)events;
}

/* The unloaded module that held [address], if one did: what a call into a library already gone lands in. */
static int unloadedModuleOf(DWORD64 address, char *name, size_t size, DWORD64 *offset) {
    PULONG elementSize, elementCount;
    const char *events = unloadEvents(&elementSize, &elementCount);
    if (events == NULL) return 0;
    for (ULONG i = 0; i < *elementCount; i++) {
        const UnloadEvent *event = (const UnloadEvent *)(events + (size_t)i * *elementSize);
        if (event->base == 0 || address < event->base || address >= event->base + event->size) continue;
        WideCharToMultiByte(CP_UTF8, 0, event->name, 32, name, (int)size, NULL, NULL);
        name[size - 1] = 0;
        *offset = address - event->base;
        return 1;
    }
    return 0;
}

/*
 * The function holding [address] by the COFF symbol table in its module's own file, which names the functions of what a
 * mingw toolchain linked, a Kotlin/Native program's among them: dbghelp reads no such table. The nearest function at or
 * before it in its section, as the symbols carry no sizes, written into [name] with the distance [into] it.
 */
static int coffSymbol(DWORD64 address, char *name, size_t size, DWORD64 *into) {
    HMODULE module;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCWSTR)(ULONG_PTR)address, &module)) return 0;
    /* The loaded headers say at once that most modules have no table: no file is opened for those. */
    const char *base = (const char *)module;
    const IMAGE_NT_HEADERS64 *nt = (const IMAGE_NT_HEADERS64 *)(base + ((const IMAGE_DOS_HEADER *)base)->e_lfanew);
    DWORD64 table = nt->FileHeader.PointerToSymbolTable, count = nt->FileHeader.NumberOfSymbols;
    if (nt->Signature != IMAGE_NT_SIGNATURE || table == 0 || count == 0) return 0;
    DWORD64 at = address - (DWORD64)(ULONG_PTR)base;
    const IMAGE_SECTION_HEADER *sections = IMAGE_FIRST_SECTION(nt);
    int section = 0;
    for (int i = 0; i < nt->FileHeader.NumberOfSections; i++) {
        if (at >= sections[i].VirtualAddress && at < (DWORD64)sections[i].VirtualAddress + sections[i].Misc.VirtualSize) section = i + 1;
    }
    if (section == 0) return 0;
    DWORD64 offset = at - sections[section - 1].VirtualAddress;
    static WCHAR path[4200];
    DWORD length = GetModuleFileNameW(module, path, 4200);
    if (length == 0 || length >= 4200) return 0;
    HANDLE file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) return 0;
    int found = 0;
    LARGE_INTEGER whole;
    HANDLE mapping = GetFileSizeEx(file, &whole) ? CreateFileMappingW(file, NULL, PAGE_READONLY, 0, 0, NULL) : NULL;
    const char *view = mapping != NULL ? (const char *)MapViewOfFile(mapping, FILE_MAP_READ, 0, 0, 0) : NULL;
    DWORD64 strings = table + count * IMAGE_SIZEOF_SYMBOL;
    if (view != NULL && strings <= (DWORD64)whole.QuadPart) {
        const char *best = NULL;
        size_t most = 0;
        DWORD64 bestAt = 0;
        for (DWORD64 i = 0; i < count; i++) {
            const char *raw = view + table + i * IMAGE_SIZEOF_SYMBOL;
            IMAGE_SYMBOL symbol;
            memcpy(&symbol, raw, IMAGE_SIZEOF_SYMBOL);
            i += symbol.NumberOfAuxSymbols;
            if (symbol.SectionNumber != section || symbol.Value > offset || (best != NULL && symbol.Value < bestAt)) continue;
            if (symbol.StorageClass != IMAGE_SYM_CLASS_EXTERNAL && symbol.StorageClass != IMAGE_SYM_CLASS_STATIC) continue;
            const char *text = raw;
            size_t room = IMAGE_SIZEOF_SHORT_NAME;
            if (symbol.N.Name.Short == 0) {
                DWORD64 stands = strings + symbol.N.Name.Long;
                if (stands >= (DWORD64)whole.QuadPart) continue;
                text = view + stands;
                room = (size_t)((DWORD64)whole.QuadPart - stands);
            }
            /* A section's own symbol (.text) is no function. */
            if (text[0] == '.' || text[0] == 0) continue;
            best = text;
            bestAt = symbol.Value;
            most = strnlen(text, room < size ? room : size - 1);
        }
        if (best != NULL) {
            memcpy(name, best, most);
            name[most] = 0;
            *into = offset - bestAt;
            found = 1;
        }
    }
    if (view != NULL) UnmapViewOfFile(view);
    if (mapping != NULL) CloseHandle(mapping);
    CloseHandle(file);
    return found;
}

static void describeAddress(Out *out, DWORD64 address) {
    char module[512], function[256];
    DWORD64 offset, into;
    if (moduleOf(address, module, sizeof module, &offset)) {
        say(out, "%s+0x%llx", module, (unsigned long long)offset);
        if (coffSymbol(address, function, sizeof function, &into)) {
            say(out, " (%s+0x%llx)", function, (unsigned long long)into);
        } else if (symFromAddr != NULL && symbolsReady) {
            union { SYMBOL_INFO info; char space[sizeof(SYMBOL_INFO) + 256]; } symbol;
            memset(&symbol, 0, sizeof symbol);
            symbol.info.SizeOfStruct = sizeof(SYMBOL_INFO);
            symbol.info.MaxNameLen = 255;
            DWORD64 displacement = 0;
            if (symFromAddr(symbols, address, &displacement, &symbol.info)) say(out, " (%s+0x%llx)", symbol.info.Name, (unsigned long long)displacement);
        }
    } else if (unloadedModuleOf(address, module, sizeof module, &offset)) {
        say(out, "in %s+0x%llx, a module already unloaded", module, (unsigned long long)offset);
    } else if (address == 0) {
        say(out, "address 0");
    } else {
        say(out, "in no module (%s)", executable((const void *)(ULONG_PTR)address) ? "code the JVM compiled, or other generated code" : "memory that holds no code");
    }
}

/* The most of a thread's stack that is copied for its walk: some thousand frames. */
#define STACK_COPIED (256 * 1024)

/* A thread's stack from its stack pointer up, as it stood when its registers were read. Written by the reporting thread alone. */
static struct {
    DWORD64 from;
    SIZE_T size;
    char *bytes;
} stackCopy;

/* Copies the suspended thread's stack, by calls into the kernel alone. Without it a thread that runs on is walked over a stack that changes. */
static void copyStack(DWORD64 from) {
    MEMORY_BASIC_INFORMATION region;
    SIZE_T size, copied = 0;
    stackCopy.size = 0;
    if (stackCopy.bytes == NULL || VirtualQuery((const void *)(ULONG_PTR)from, &region, sizeof region) == 0) return;
    size = (SIZE_T)((DWORD64)(ULONG_PTR)region.BaseAddress + region.RegionSize - from);
    if (size > STACK_COPIED) size = STACK_COPIED;
    if (!ReadProcessMemory(GetCurrentProcess(), (const void *)(ULONG_PTR)from, stackCopy.bytes, size, &copied)) return;
    stackCopy.from = from;
    stackCopy.size = copied;
}

/* What a walk reads: the copied stack where it lies in it, the process's memory elsewhere (the code's unwind information). */
static BOOL CALLBACK readForWalk(HANDLE process, DWORD64 address, PVOID into, DWORD size, LPDWORD read) {
    SIZE_T copied = 0;
    (void)process;
    if (address >= stackCopy.from && address - stackCopy.from < stackCopy.size && size <= stackCopy.size - (address - stackCopy.from)) {
        memcpy(into, stackCopy.bytes + (address - stackCopy.from), size);
        *read = size;
        return TRUE;
    }
    BOOL got = ReadProcessMemory(GetCurrentProcess(), (const void *)(ULONG_PTR)address, into, size, &copied);
    *read = (DWORD)copied;
    return got;
}

/* Walks from [start]; [copied] when the thread runs on and its stack is in [stackCopy], else the thread stands still. */
static void walk(Out *out, HANDLE thread, const CONTEXT *start, BOOL copied) {
    CONTEXT c = *start;
    int frame = 0;
    /* A jump into memory that holds no code leaves no unwind information: its caller is the return address the call pushed. */
    if (!executable((const void *)(ULONG_PTR)c.Rip)) {
        DWORD64 back;
        say(out, "    #%-2d 0x%016llx ", frame++, (unsigned long long)c.Rip);
        describeAddress(out, c.Rip);
        put(out, "\n", 1);
        if (!readPointer(c.Rsp, &back)) return;
        c.Rip = back;
        c.Rsp += 8;
    }
    if (stackWalk64 == NULL || symbols == NULL) return;
    STACKFRAME64 f;
    memset(&f, 0, sizeof f);
    f.AddrPC.Offset = c.Rip;
    f.AddrPC.Mode = AddrModeFlat;
    f.AddrFrame.Offset = c.Rbp;
    f.AddrFrame.Mode = AddrModeFlat;
    f.AddrStack.Offset = c.Rsp;
    f.AddrStack.Mode = AddrModeFlat;
    while (frame < MAX_FRAMES) {
        if (!stackWalk64(IMAGE_FILE_MACHINE_AMD64, symbols, thread, &f, &c, copied ? readForWalk : NULL, symFunctionTableAccess64, symGetModuleBase64, NULL)) break;
        if (f.AddrPC.Offset == 0) break;
        /* Past a frame with no unwind information the walk reads guesses: one landing outside any code is no frame, and ends it. */
        if (!executable((const void *)(ULONG_PTR)f.AddrPC.Offset)) {
            say(out, "    (the walk stops: the next frame has no unwind information, as Java's compiled frames have none; java-threads.txt has the Java frames)\n");
            break;
        }
        say(out, "    #%-2d 0x%016llx ", frame++, (unsigned long long)f.AddrPC.Offset);
        describeAddress(out, f.AddrPC.Offset);
        put(out, "\n", 1);
    }
}

static void threadName(DWORD id, HANDLE thread, char *name, size_t size) {
    snprintf(name, size, "thread %lu", (unsigned long)id);
    if (getThreadDescription == NULL || thread == NULL) return;
    PWSTR description = NULL;
    if (SUCCEEDED(getThreadDescription(thread, &description)) && description != NULL) {
        if (description[0] != 0) {
            char utf8[256];
            WideCharToMultiByte(CP_UTF8, 0, description, -1, utf8, sizeof utf8, NULL, NULL);
            utf8[sizeof utf8 - 1] = 0;
            snprintf(name, size, "thread %lu \"%s\"", (unsigned long)id, utf8);
        }
        LocalFree(description);
    }
}

static void writeOtherThreads(Out *out) {
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0);
    if (snapshot == INVALID_HANDLE_VALUE) return;
    THREADENTRY32 entry;
    entry.dwSize = sizeof entry;
    stackCopy.bytes = VirtualAlloc(NULL, STACK_COPIED, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    DWORD self = GetCurrentThreadId(), process = GetCurrentProcessId();
    say(out, "Every thread but the one that crashed, by its native stack:\n");
    for (BOOL more = Thread32First(snapshot, &entry); more; more = Thread32Next(snapshot, &entry)) {
        if (entry.th32OwnerProcessID != process || entry.th32ThreadID == self || entry.th32ThreadID == crashThread) continue;
        HANDLE thread = OpenThread(THREAD_SUSPEND_RESUME | THREAD_GET_CONTEXT | THREAD_QUERY_LIMITED_INFORMATION, FALSE, entry.th32ThreadID);
        if (thread == NULL) continue;
        char name[320];
        threadName(entry.th32ThreadID, thread, name, sizeof name);
        CONTEXT c;
        memset(&c, 0, sizeof c);
        c.ContextFlags = CONTEXT_FULL;
        /* Suspended only to read its registers and copy its stack, by calls into the kernel alone: whatever lock it holds, nothing here waits for it. */
        BOOL got = SuspendThread(thread) != (DWORD)-1;
        if (got) {
            got = GetThreadContext(thread, &c);
            if (got) copyStack(c.Rsp);
            ResumeThread(thread);
        }
        say(out, "\n  %s\n", name);
        if (got) walk(out, thread, &c, TRUE);
        flush(out);
        CloseHandle(thread);
    }
    CloseHandle(snapshot);
    if (stackCopy.bytes != NULL) VirtualFree(stackCopy.bytes, 0, MEM_RELEASE);
    stackCopy.bytes = NULL;
    stackCopy.size = 0;
}

static void writeModules(Out *out) {
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPMODULE, 0);
    if (snapshot != INVALID_HANDLE_VALUE) {
        MODULEENTRY32W entry;
        entry.dwSize = sizeof entry;
        say(out, "Modules:\n");
        for (BOOL more = Module32FirstW(snapshot, &entry); more; more = Module32NextW(snapshot, &entry)) {
            char path[1024];
            WideCharToMultiByte(CP_UTF8, 0, entry.szExePath, -1, path, sizeof path, NULL, NULL);
            path[sizeof path - 1] = 0;
            say(out, "  0x%016llx-0x%016llx %s\n", (unsigned long long)(ULONG_PTR)entry.modBaseAddr,
                (unsigned long long)((ULONG_PTR)entry.modBaseAddr + entry.modBaseSize), path);
        }
        CloseHandle(snapshot);
    }
    {
        PULONG elementSize, elementCount;
        const char *events = unloadEvents(&elementSize, &elementCount);
        if (events != NULL) {
            int any = 0;
            for (ULONG i = 0; i < *elementCount; i++) {
                const UnloadEvent *event = (const UnloadEvent *)(events + (size_t)i * *elementSize);
                if (event->base == 0) continue;
                if (!any) say(out, "\nModules unloaded (the last %lu at most):\n", (unsigned long)*elementCount);
                any = 1;
                char name[128];
                WideCharToMultiByte(CP_UTF8, 0, event->name, 32, name, sizeof name, NULL, NULL);
                name[sizeof name - 1] = 0;
                say(out, "  0x%016llx-0x%016llx %s\n", (unsigned long long)event->base, (unsigned long long)(event->base + event->size), name);
            }
        }
    }
}

static void writeRegisters(Out *out, const CONTEXT *c) {
    say(out, "\nRegisters:\n");
    say(out, "  rip 0x%016llx  rsp 0x%016llx  rbp 0x%016llx  eflags 0x%08lx\n", c->Rip, c->Rsp, c->Rbp, (unsigned long)c->EFlags);
    say(out, "  rax 0x%016llx  rbx 0x%016llx  rcx 0x%016llx  rdx 0x%016llx\n", c->Rax, c->Rbx, c->Rcx, c->Rdx);
    say(out, "  rsi 0x%016llx  rdi 0x%016llx  r8  0x%016llx  r9  0x%016llx\n", c->Rsi, c->Rdi, c->R8, c->R9);
    say(out, "  r10 0x%016llx  r11 0x%016llx  r12 0x%016llx  r13 0x%016llx\n", c->R10, c->R11, c->R12, c->R13);
    say(out, "  r14 0x%016llx  r15 0x%016llx\n", c->R14, c->R15);
}

static void writeHeader(Out *out, const char *what) {
    char time[64];
    stamp(time, sizeof time);
    WCHAR exe[MAX_PATH];
    char exeUtf8[1024] = "";
    if (GetModuleFileNameW(NULL, exe, MAX_PATH)) WideCharToMultiByte(CP_UTF8, 0, exe, -1, exeUtf8, sizeof exeUtf8, NULL, NULL);
    say(out, "Crash report: %s\n\n", what);
    say(out, "app: %s\ntime: %s\nprocess: %lu (%s)\n", appName, time, (unsigned long)GetCurrentProcessId(), exeUtf8);
}

/* The crash itself: what it was, where, and the crashing thread's stack. */
static void writeCrash(Out *out, EXCEPTION_POINTERS *pointers) {
    EXCEPTION_RECORD *record = pointers->ExceptionRecord;
    CONTEXT *c = pointers->ContextRecord;
    DWORD64 at = (DWORD64)(ULONG_PTR)record->ExceptionAddress;
    say(out, "\nWhat happened: %s (0x%08lX) at 0x%016llx, ", exceptionName(record->ExceptionCode), (unsigned long)record->ExceptionCode, (unsigned long long)at);
    describeAddress(out, at);
    put(out, "\n", 1);
    if (abortReason[0] != 0) say(out, "  What ended it said: %s\n", abortReason);
    if (record->ExceptionCode == EXCEPTION_ACCESS_VIOLATION && record->NumberParameters >= 2) {
        const char *kind = record->ExceptionInformation[0] == 0 ? "reading" : record->ExceptionInformation[0] == 1 ? "writing" : "executing";
        say(out, "  %s address 0x%016llx\n", kind, (unsigned long long)record->ExceptionInformation[1]);
    }
    if (!executable((const void *)(ULONG_PTR)c->Rip)) {
        DWORD64 back;
        if (readPointer(c->Rsp, &back) && executable((const void *)(ULONG_PTR)back)) {
            say(out, "  A call into memory that holds no code (a null, freed or unloaded function pointer), made from ");
            describeAddress(out, back);
            put(out, "\n", 1);
        }
    }
    char name[320];
    HANDLE thread = OpenThread(THREAD_QUERY_LIMITED_INFORMATION, FALSE, crashThread);
    threadName(crashThread, thread, name, sizeof name);
    if (thread != NULL) CloseHandle(thread);
    say(out, "Seen by: %s\n", crashHow);
    say(out, "\nThe thread that crashed, %s:\n", name);
    HANDLE crashed = OpenThread(THREAD_GET_CONTEXT | THREAD_QUERY_INFORMATION, FALSE, crashThread);
    walk(out, crashed, c, FALSE);
    if (crashed != NULL) CloseHandle(crashed);
    writeRegisters(out, c);
}

/* Opens [name] in [into] for writing through [out]. */
static void openIn(Out *out, const char *into, const char *name) {
    char path[4200];
    snprintf(path, sizeof path, "%s\\%s", into, name);
    out->used = 0;
    out->file = create(path);
}

static void closeOut(Out *out) {
    flush(out);
    if (out->file != INVALID_HANDLE_VALUE) CloseHandle(out->file);
    out->file = INVALID_HANDLE_VALUE;
}

/*
 * Readies the symbol session: on the first report, over every module loaded, searching the directory this library was
 * extracted to (where its .pdb is beside it) and then _NT_SYMBOL_PATH; on later ones, refreshed for modules loaded since.
 */
static void prepareSymbols(void) {
    if (symInitialize == NULL || symbols == NULL) return;
    if (symbolsReady) {
        if (symRefreshModuleList != NULL) symRefreshModuleList(symbols);
        return;
    }
    char path[8192];
    path[0] = 0;
    HMODULE self = NULL;
    if (GetModuleHandleExA(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCSTR)(void *)prepareSymbols, &self)) {
        DWORD length = GetModuleFileNameA(self, path, MAX_PATH);
        if (length > 0 && length < MAX_PATH) {
            char *slash = strrchr(path, '\\');
            if (slash != NULL) *slash = 0;
        } else {
            path[0] = 0;
        }
    }
    size_t used = strlen(path);
    char extra[4096];
    DWORD length = GetEnvironmentVariableA("_NT_SYMBOL_PATH", extra, sizeof extra);
    if (length > 0 && length < sizeof extra && used + 1 + length < sizeof path) {
        if (used > 0) path[used++] = ';';
        memcpy(path + used, extra, (size_t)length + 1);
    }
    symSetOptions(SYMOPT_UNDNAME | SYMOPT_DEFERRED_LOADS | SYMOPT_NO_PROMPTS | SYMOPT_FAIL_CRITICAL_ERRORS);
    symbolsReady = symInitialize(symbols, path[0] != 0 ? path : NULL, TRUE) ? 1 : 0;
}

/*
 * The report: report.txt says what happened, where and what the program was doing; threads.txt has every other thread's
 * native stack, modules.txt the modules loaded and unloaded.
 */
static void writeReport(const char *into, const char *what, EXCEPTION_POINTERS *pointers) {
    char path[4200];
    CreateDirectoryA(into, NULL);
    static Out out;
    prepareSymbols();
    /* A report the program wrote already for this end (a native program's exception, then abort()) is kept and added to. */
    snprintf(path, sizeof path, "%s\\report.txt", into);
    out.used = 0;
    out.file = pointers != NULL ? appendTo(path) : INVALID_HANDLE_VALUE;
    if (out.file != INVALID_HANDLE_VALUE) {
        say(&out, "\nThen the native crash handler saw: %s\n", what);
    } else {
        out.file = create(path);
        writeHeader(&out, what);
    }
    if (pointers != NULL) writeCrash(&out, pointers);
    say(&out, "\nBeside this report: " JAVA_THREADS_NOTE "threads.txt (every other thread's native stack)\n"
              "and modules.txt (the modules loaded, and any unloaded).\n");
    writeContext(&out);
    closeOut(&out);
    openIn(&out, into, "threads.txt");
    writeOtherThreads(&out);
    closeOut(&out);
    openIn(&out, into, "modules.txt");
    writeModules(&out);
    closeOut(&out);
}

/* The crash in one line at the end of the program's log (toolkit_crash_tell), which the program has open too: shared both ways. */
static void tellCrash(EXCEPTION_POINTERS *pointers) {
    if (tellFile[0] == 0) return;
    WCHAR wide[4200];
    if (!MultiByteToWideChar(CP_UTF8, 0, tellFile, -1, wide, 4200)) return;
    static Out out;
    out.used = 0;
    out.file = CreateFileW(wide, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (out.file == INVALID_HANDLE_VALUE) return;
    char time[64];
    logStamp(time, sizeof time);
    EXCEPTION_RECORD *record = pointers->ExceptionRecord;
    say(&out, "%s ERROR the program crashed: %s (0x%08lX) at ", time, exceptionName(record->ExceptionCode), (unsigned long)record->ExceptionCode);
    describeAddress(&out, (DWORD64)(ULONG_PTR)record->ExceptionAddress);
    if (record->ExceptionCode == EXCEPTION_ACCESS_VIOLATION && record->NumberParameters >= 2) {
        const char *kind = record->ExceptionInformation[0] == 0 ? "reading" : record->ExceptionInformation[0] == 1 ? "writing" : "executing";
        say(&out, ", %s address 0x%016llx", kind, (unsigned long long)record->ExceptionInformation[1]);
    }
    if (abortReason[0] != 0) say(&out, ", having said: %s", abortReason);
    say(&out, "; its report is in %s\n", tellReports);
    closeOut(&out);
}

/* The program that writes a dump of another: this one again (dump.c), or, for a JVM, toolkit-dump.exe; empty where there is none. */
static WCHAR dumpProgram[4200];

/*
 * Has another process write the crash's minidump into its directory, and ends it where it takes too long. The report is whole
 * already, and says so where the dump could not be written.
 */
static void writeDump(void) {
    if (dumpProgram[0] == 0) return;
    static WCHAR file[4200], line[9000];
    static char path[4200];
    snprintf(path, sizeof path, "%s\\minidump.dmp", directory);
    if (!MultiByteToWideChar(CP_UTF8, 0, path, -1, file, 4200)) return;
#if defined(TOOLKIT_CRASH_JNI)
    const WCHAR *word = L"", *space = L"";
#else
    const WCHAR *word = TOOLKIT_DUMP_WORD, *space = L" ";
#endif
    /* wsprintfW is user32's and stops at 1,024 characters: put together by hand. */
    WCHAR numbers[64];
    int n = _snwprintf(numbers, 63, L"%lu %lu %llx", (unsigned long)GetCurrentProcessId(), (unsigned long)crashThread, (unsigned long long)(ULONG_PTR)&crashCopy);
    if (n < 0) return;
    numbers[n] = 0;
    line[0] = 0;
    const WCHAR *parts[] = {L"\"", dumpProgram, L"\" ", word, space, numbers, L" \"", file, L"\""};
    for (size_t i = 0; i < sizeof parts / sizeof parts[0]; i++) wcscat(line, parts[i]);
    STARTUPINFOW startup;
    PROCESS_INFORMATION process;
    memset(&startup, 0, sizeof startup);
    startup.cb = sizeof startup;
    DWORD failed = ERROR_SUCCESS;
    if (CreateProcessW(dumpProgram, line, NULL, NULL, FALSE, CREATE_NO_WINDOW, NULL, NULL, &startup, &process)) {
        if (WaitForSingleObject(process.hProcess, DUMP_WAIT_MS) != WAIT_OBJECT_0) {
            TerminateProcess(process.hProcess, ERROR_TIMEOUT);
            WaitForSingleObject(process.hProcess, 1000);
            DeleteFileW(file);
            failed = ERROR_TIMEOUT;
        } else {
            GetExitCodeProcess(process.hProcess, &failed);
        }
        CloseHandle(process.hThread);
        CloseHandle(process.hProcess);
    } else {
        failed = GetLastError();
    }
    static Out out;
    snprintf(path, sizeof path, "%s\\report.txt", directory);
    out.used = 0;
    out.file = appendTo(path);
    if (failed == ERROR_SUCCESS) say(&out, "\nminidump.dmp beside this report is the process as it crashed, for a debugger.\n");
    else say(&out, "\nNo minidump was written: Windows' error %lu.\n", (unsigned long)failed);
    closeOut(&out);
}

static DWORD WINAPI reporter(LPVOID unused) {
    (void)unused;
    attachReporter();
    reporterThread = GetCurrentThreadId();
    for (;;) {
        WaitForSingleObject(crashEvent, INFINITE);
        char javaFile[4200];
        if (state == 2) {
            writeReport(directory, crashPointers->ExceptionRecord->ExceptionCode == EXCEPTION_ACCESS_VIOLATION ? "the process crashed (access violation)" : "the process crashed", crashPointers);
            tellCrash(crashPointers);
            SetEvent(nativeDone);
            snprintf(javaFile, sizeof javaFile, "%s\\java-threads.txt", directory);
        } else {
            writeReport(requestDirectory, requestReason, NULL);
            SetEvent(nativeDone);
            snprintf(javaFile, sizeof javaFile, "%s\\java-threads.txt", requestDirectory);
        }
        writeJavaThreads(javaFile);
        SetEvent(javaDone);
        /* Last, as all the rest is kept by then whatever becomes of it. */
        if (state == 2) writeDump();
        SetEvent(dumpDone);
        /*
         * A report asked for is over only now, whether or not its asker still waits: until then no other may start,
         * so no late SetEvent of this one releases the next one's waiter early.
         */
        if (InterlockedCompareExchange(&state, 0, 1) == 1) SetEvent(idle);
    }
    return 0;
}

/* Hands a crash on this thread to the reporter and waits for it. Returns once the report is written, or given up on. */
static void report(EXCEPTION_POINTERS *pointers, const char *how) {
    DWORD self = GetCurrentThreadId();
    /* The reporter itself crashing: nothing is left to write its report. */
    if (self == reporterThread) return;
    ULONGLONG deadline = GetTickCount64() + NATIVE_WAIT_MS + JAVA_WAIT_MS;
    for (;;) {
        LONG was = InterlockedCompareExchange(&state, 2, 0);
        if (was == 0) break;
        if (was == 2) {
            /* Another thread crashed first, or this one crashed while reporting: let that report finish. */
            if (self != crashThread) WaitForSingleObject(dumpDone, NATIVE_WAIT_MS + JAVA_WAIT_MS + DUMP_WAIT_MS + DUMP_START_MS);
            return;
        }
        /* A report asked for is being written: the crash is reported once it is done. */
        ULONGLONG now = GetTickCount64();
        if (now >= deadline) return;
        WaitForSingleObject(idle, (DWORD)(deadline - now));
    }
    crashThread = self;
    crashRecord = *pointers->ExceptionRecord;
    crashRecord.ExceptionRecord = NULL;
    crashContext = *pointers->ContextRecord;
    crashCopy.ExceptionRecord = &crashRecord;
    crashCopy.ContextRecord = &crashContext;
    crashPointers = &crashCopy;
    crashHow = how;
    ResetEvent(nativeDone);
    ResetEvent(javaDone);
    ResetEvent(dumpDone);
    SetEvent(crashEvent);
    WaitForSingleObject(nativeDone, NATIVE_WAIT_MS);
    WaitForSingleObject(javaDone, JAVA_WAIT_MS);
    if (dumpProgram[0] != 0) WaitForSingleObject(dumpDone, DUMP_WAIT_MS + DUMP_START_MS);
}

static LONG CALLBACK vectored(EXCEPTION_POINTERS *pointers) {
    EXCEPTION_RECORD *record = pointers->ExceptionRecord;
    if (record->ExceptionCode != EXCEPTION_ACCESS_VIOLATION) return EXCEPTION_CONTINUE_SEARCH;
    int executing = record->NumberParameters >= 2 && record->ExceptionInformation[0] == 8;
    if (!executing && executable(record->ExceptionAddress)) return EXCEPTION_CONTINUE_SEARCH;
    report(pointers, "caught first: a jump to memory that holds no code, which nothing can recover");
    return EXCEPTION_CONTINUE_SEARCH;
}

static LONG WINAPI unhandled(EXCEPTION_POINTERS *pointers) {
    report(pointers, "caught once no other handler took it");
    LONG next = previousFilter != NULL ? previousFilter(pointers) : EXCEPTION_CONTINUE_SEARCH;
    /* Reported: the process ends here, with no Windows Error Reporting window in front of the person. */
    return next == EXCEPTION_CONTINUE_SEARCH ? EXCEPTION_EXECUTE_HANDLER : next;
}

/* abort(), from any module on the shared C runtime: reported where it was called, then the runtime ends the process. */
static void __cdecl aborted(int signal) {
    (void)signal;
    CONTEXT c;
    RtlCaptureContext(&c);
    EXCEPTION_RECORD record;
    memset(&record, 0, sizeof record);
    record.ExceptionCode = STATUS_FATAL_APP_EXIT;
    record.ExceptionAddress = (PVOID)(ULONG_PTR)c.Rip;
    EXCEPTION_POINTERS pointers = {&record, &c};
    report(&pointers, "abort() was called");
}

static void keepStackRoom(void) {
    ULONG guarantee = 64 * 1024;
    SetThreadStackGuarantee(&guarantee);
}

#if !defined(TOOLKIT_CRASH_JNI)
/*
 * Every thread of a native program as it starts, whoever starts it (a Kotlin worker, a library): Windows calls what the
 * program's thread-local storage directory lists, which the C runtime gathers from the .CRT$XL sections.
 */
static void NTAPI threadStarts(PVOID module, DWORD reason, PVOID reserved) {
    (void)module;
    (void)reserved;
    if (reason == DLL_THREAD_ATTACH) keepStackRoom();
}
__attribute__((section(".CRT$XLD"), used)) static const PIMAGE_TLS_CALLBACK threadStartsListed = threadStarts;
#endif

static int installPlatform(void) {
    HMODULE dbghelp = LoadLibraryExW(L"dbghelp.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    if (dbghelp != NULL) {
        symInitialize = (SymInitializeFn)(void *)GetProcAddress(dbghelp, "SymInitialize");
        symSetOptions = (SymSetOptionsFn)(void *)GetProcAddress(dbghelp, "SymSetOptions");
        symFromAddr = (SymFromAddrFn)(void *)GetProcAddress(dbghelp, "SymFromAddr");
        symRefreshModuleList = (SymRefreshModuleListFn)(void *)GetProcAddress(dbghelp, "SymRefreshModuleList");
        stackWalk64 = (StackWalk64Fn)(void *)GetProcAddress(dbghelp, "StackWalk64");
        symFunctionTableAccess64 = (PFUNCTION_TABLE_ACCESS_ROUTINE64)(void *)GetProcAddress(dbghelp, "SymFunctionTableAccess64");
        symGetModuleBase64 = (PGET_MODULE_BASE_ROUTINE64)(void *)GetProcAddress(dbghelp, "SymGetModuleBase64");
        if (symSetOptions == NULL) symInitialize = NULL;
        if (!DuplicateHandle(GetCurrentProcess(), GetCurrentProcess(), GetCurrentProcess(), &symbols, 0, FALSE, DUPLICATE_SAME_ACCESS)) symbols = NULL;
    }
    getThreadDescription = (GetThreadDescriptionFn)(void *)GetProcAddress(GetModuleHandleW(L"kernel32.dll"), "GetThreadDescription");
    rtlGetUnloadEventTraceEx = (RtlGetUnloadEventTraceExFn)(void *)GetProcAddress(GetModuleHandleW(L"ntdll.dll"), "RtlGetUnloadEventTraceEx");
    crashEvent = CreateEventW(NULL, FALSE, FALSE, NULL);
    nativeDone = CreateEventW(NULL, TRUE, FALSE, NULL);
    javaDone = CreateEventW(NULL, TRUE, FALSE, NULL);
    dumpDone = CreateEventW(NULL, TRUE, FALSE, NULL);
    idle = CreateEventW(NULL, TRUE, TRUE, NULL);
    if (crashEvent == NULL || nativeDone == NULL || javaDone == NULL || dumpDone == NULL || idle == NULL) return 0;
#if !defined(TOOLKIT_CRASH_JNI)
    /* This program writes its own dump, started again: only one that holds dump.c, as any other would run a second time. */
    HMODULE self = NULL;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCWSTR)(void *)toolkit_dump_linked, &self);
    if ((toolkit_dump_linked() && self == GetModuleHandleW(NULL)) || GetProcAddress(GetModuleHandleW(NULL), "toolkit_dump_linked") != NULL) {
        DWORD length = GetModuleFileNameW(NULL, dumpProgram, 4200);
        if (length == 0 || length >= 4200) dumpProgram[0] = 0;
    }
#endif
    HANDLE thread = CreateThread(NULL, 1 << 20, reporter, NULL, 0, NULL);
    if (thread == NULL) return 0;
    CloseHandle(thread);
    /*
     * A stack overflow's handler runs on what is left of the stack: keep room for it to hand the crash over. This sets
     * the installing thread's (the program's main thread); a native program's others have theirs as they start
     * (threadStarts), and the JVM gives the threads it starts guard pages of its own.
     */
    keepStackRoom();
    AddVectoredExceptionHandler(1, vectored);
    previousFilter = SetUnhandledExceptionFilter(unhandled);
    /* abort() reports, then ends the process quietly: no message box, no fail-fast past every handler. */
    signal(SIGABRT, aborted);
    /* Kotlin/Native's mingw links msvcrt.dll, which has no _set_abort_behavior: its abort() raises SIGABRT, handled above, and never fails fast. */
#if defined(_UCRT) || defined(_MSC_VER) || defined(TOOLKIT_CRASH_JNI)
    _set_abort_behavior(0, _WRITE_ABORT_MSG | _CALL_REPORTFAULT);
#endif
    return 1;
}

/* Asks the reporter for a report of the process as it is; the reporter frees the slot once done, even after this gives up waiting. */
static int requestReport(const char *into, const char *reason) {
    /* The one asked for just before frees the slot a moment after its asker went on: this one would lack all but its first file. */
    ULONGLONG deadline = GetTickCount64() + SLOT_WAIT_MS;
    LONG was;
    while ((was = InterlockedCompareExchange(&state, 1, 0)) != 0) {
        if (was != 1 || GetTickCount64() >= deadline) return 0;
        Sleep(1);
    }
    ResetEvent(idle);
    crashThread = 0; /* no thread crashed: the asker's own stack belongs in threads.txt with the rest */
    snprintf(requestDirectory, sizeof requestDirectory, "%s", into);
    snprintf(requestReason, sizeof requestReason, "%s", reason);
    ResetEvent(nativeDone);
    ResetEvent(javaDone);
    ResetEvent(dumpDone);
    SetEvent(crashEvent);
    WaitForSingleObject(nativeDone, NATIVE_WAIT_MS);
    WaitForSingleObject(javaDone, JAVA_WAIT_MS);
    return 1;
}

static DWORD WINAPI crashingThread(LPVOID kind) {
    if ((intptr_t)kind == 2) *(volatile int *)0 = 1;
    void (*volatile nothing)(void) = NULL;
    nothing();
    return 0;
}

static void crashOnPurpose(int kind) {
    if (kind == 1) {
        void (*volatile nothing)(void) = NULL;
        nothing();
    } else if (kind == 2 || kind == 3) {
        HANDLE thread = CreateThread(NULL, 0, crashingThread, (LPVOID)(intptr_t)kind, 0, NULL);
        if (thread != NULL) WaitForSingleObject(thread, INFINITE);
    } else if (kind == 4) {
        abort();
    }
}

#else

/* ==================================== Linux and macOS ==================================== */

#if defined(__APPLE__)
/* A thread's id as the system names it: its 64-bit id on macOS (pthread_threadid_np), the kernel's task id on Linux. */
typedef uint64_t ThreadId;
static ThreadId threadId(void) {
    uint64_t id = 0;
    pthread_threadid_np(NULL, &id);
    return id;
}
#else
typedef pid_t ThreadId;
static ThreadId threadId(void) { return (pid_t)syscall(SYS_gettid); }
#endif

static const int SIGNALS[] = {SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT};
#define SIGNAL_COUNT (sizeof SIGNALS / sizeof SIGNALS[0])
static struct sigaction previous[SIGNAL_COUNT];
static int toReporter[2] = {-1, -1}, fromReporter[2] = {-1, -1};
static volatile int state; /* 0 idle, 1 a report asked for, 2 crashed */
static int crashSignal;
static volatile int reportFinished;
static void *crashAddress, *crashPc;
static uintptr_t crashSp, crashFp, crashLink;
static int crashJumped;
static ThreadId crashThread;
static void *frames[MAX_FRAMES];
static int frameCount;
static ThreadId reporterThread;
/*
 * Whether backtrace() may run in the signal handler: from glibc 2.35 the unwinder finds code without dl_iterate_phdr's
 * lock (_dl_find_object), so a crash inside dlopen or dlclose cannot deadlock it. Before that, the frame pointers' chain.
 * macOS's backtrace walks the frame pointers itself, which every function there keeps, taking no lock.
 */
static int unwindInHandler;
static char requestDirectory[4096];
static char requestReason[1024];

#if defined(__APPLE__)
/*
 * The function holding [address] in the Mach-O image loaded at [base], from its full symbol table (LC_SYMTAB, which
 * the loader maps with the rest of __LINKEDIT), naming the static functions dladdr cannot: the nearest function symbol
 * at or before it, as Mach-O symbols carry no sizes. Written into [name], with the distance into it.
 */
static int imageSymbol(const void *base, uintptr_t address, char *name, size_t size, uintptr_t *into) {
    const struct mach_header_64 *header = (const struct mach_header_64 *)base;
    if (header->magic != MH_MAGIC_64) return 0;
    const struct load_command *command = (const struct load_command *)(header + 1);
    const struct symtab_command *table = NULL;
    const struct segment_command_64 *text = NULL, *linkedit = NULL;
    for (uint32_t i = 0; i < header->ncmds; i++) {
        if (command->cmd == LC_SYMTAB) table = (const struct symtab_command *)command;
        else if (command->cmd == LC_SEGMENT_64) {
            const struct segment_command_64 *segment = (const struct segment_command_64 *)command;
            if (strcmp(segment->segname, SEG_TEXT) == 0) text = segment;
            else if (strcmp(segment->segname, SEG_LINKEDIT) == 0) linkedit = segment;
        }
        command = (const struct load_command *)((const char *)command + command->cmdsize);
    }
    if (table == NULL || text == NULL || linkedit == NULL) return 0;
    uintptr_t slide = (uintptr_t)base - (uintptr_t)text->vmaddr;
    const char *linked = (const char *)(slide + linkedit->vmaddr - linkedit->fileoff);
    const struct nlist_64 *symbols = (const struct nlist_64 *)(linked + table->symoff);
    const char *strings = linked + table->stroff;
    uintptr_t unslid = address - slide, best = 0;
    const char *found = NULL;
    for (uint32_t k = 0; k < table->nsyms; k++) {
        const struct nlist_64 *symbol = &symbols[k];
        if ((symbol->n_type & N_STAB) || (symbol->n_type & N_TYPE) != N_SECT || symbol->n_value > unslid || symbol->n_value < best) continue;
        if (symbol->n_un.n_strx == 0 || symbol->n_un.n_strx >= table->strsize) continue;
        best = symbol->n_value;
        found = strings + symbol->n_un.n_strx;
    }
    if (found == NULL) return 0;
    /* C names carry a leading underscore in Mach-O. */
    if (found[0] == '_') found++;
    size_t most = strnlen(found, size - 1);
    memcpy(name, found, most);
    name[most] = 0;
    *into = unslid - best;
    return 1;
}
#else
/*
 * The function holding [offset] in the ELF file [path], from its full symbol table (.symtab), which names the static
 * functions dladdr cannot, as the JVM's hs_err does: written into [name], with the distance into it. Read on the
 * reporter's thread, never in the signal handler.
 */
static int elfSymbol(const char *path, uintptr_t offset, char *name, size_t size, uintptr_t *into) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    struct stat st;
    int found = 0;
    if (fstat(fd, &st) == 0 && st.st_size >= (off_t)sizeof(Elf64_Ehdr)) {
        const unsigned char *file = mmap(NULL, (size_t)st.st_size, PROT_READ, MAP_PRIVATE, fd, 0);
        if (file != MAP_FAILED) {
            size_t length = (size_t)st.st_size;
            const Elf64_Ehdr *header = (const Elf64_Ehdr *)file;
            if (memcmp(header->e_ident, ELFMAG, SELFMAG) == 0 && header->e_ident[EI_CLASS] == ELFCLASS64 &&
                header->e_shoff != 0 && header->e_shentsize == sizeof(Elf64_Shdr) &&
                header->e_shoff + (size_t)header->e_shnum * sizeof(Elf64_Shdr) <= length) {
                const Elf64_Shdr *sections = (const Elf64_Shdr *)(file + header->e_shoff);
                uintptr_t best = 0;
                for (int i = 0; i < header->e_shnum && !found; i++) {
                    if (sections[i].sh_type != SHT_SYMTAB || sections[i].sh_link >= header->e_shnum) continue;
                    const Elf64_Shdr *strings = &sections[sections[i].sh_link];
                    if (sections[i].sh_offset + sections[i].sh_size > length || strings->sh_offset + strings->sh_size > length) continue;
                    const Elf64_Sym *symbols = (const Elf64_Sym *)(file + sections[i].sh_offset);
                    size_t count = sections[i].sh_size / sizeof(Elf64_Sym);
                    for (size_t k = 0; k < count; k++) {
                        const Elf64_Sym *symbol = &symbols[k];
                        if (ELF64_ST_TYPE(symbol->st_info) != STT_FUNC || symbol->st_value == 0 || symbol->st_name >= strings->sh_size) continue;
                        if (offset < symbol->st_value || offset >= symbol->st_value + (symbol->st_size > 0 ? symbol->st_size : 1)) continue;
                        if (found && symbol->st_value < best) continue;
                        const char *text = (const char *)(file + strings->sh_offset + symbol->st_name);
                        size_t most = strnlen(text, strings->sh_size - symbol->st_name);
                        if (most >= size) most = size - 1;
                        memcpy(name, text, most);
                        name[most] = 0;
                        best = symbol->st_value;
                        *into = offset - symbol->st_value;
                        found = 1;
                    }
                }
            }
            munmap((void *)file, length);
        }
    }
    close(fd);
    return found;
}
#endif

static void describeAddress(Out *out, void *address) {
    Dl_info info;
    if (address != NULL && dladdr(address, &info) && info.dli_fname != NULL) {
        const char *base = strrchr(info.dli_fname, '/');
        uintptr_t offset = (uintptr_t)((char *)address - (char *)info.dli_fbase);
        say(out, "%s+0x%lx", base != NULL ? base + 1 : info.dli_fname, (unsigned long)offset);
        char name[256];
        uintptr_t into;
#if defined(__APPLE__)
        if (imageSymbol(info.dli_fbase, (uintptr_t)address, name, sizeof name, &into)) say(out, " (%s+0x%lx)", name, (unsigned long)into);
#else
        /* A shared library's symbols count from where it is loaded; an executable built not to move, from 0. */
        const Elf64_Ehdr *loaded = (const Elf64_Ehdr *)info.dli_fbase;
        uintptr_t at = loaded->e_type == ET_EXEC ? (uintptr_t)address : offset;
        /* A call that never returns (to abort()) may end its function: its return address is then just past the end. */
        if (elfSymbol(info.dli_fname, at, name, sizeof name, &into) || (at > 0 && elfSymbol(info.dli_fname, at - 1, name, sizeof name, &into) && ++into)) say(out, " (%s+0x%lx)", name, (unsigned long)into);
#endif
        else if (info.dli_sname != NULL) say(out, " (%s+0x%lx)", info.dli_sname, (unsigned long)((char *)address - (char *)info.dli_saddr));
    } else if (address == NULL) {
        say(out, "address 0");
    } else {
        say(out, "in no module (code the JVM compiled, or memory that holds no code)");
    }
}

static const char *signalName(int signal) {
    switch (signal) {
    case SIGSEGV: return "segmentation fault (SIGSEGV)";
    case SIGBUS: return "bus error (SIGBUS)";
    case SIGILL: return "illegal instruction (SIGILL)";
    case SIGFPE: return "arithmetic fault (SIGFPE)";
    case SIGABRT: return "abort (SIGABRT)";
    default: return "signal";
    }
}

static int create(const char *path) { return open(path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644); }

/* [path] opened to be written at its end, where it is there already; -1 where it is not. */
static int appendTo(const char *path) { return open(path, O_WRONLY | O_APPEND | O_CLOEXEC); }

static void writeHeader(Out *out, const char *what) {
    char time[64], exe[1024];
    stamp(time, sizeof time);
#if defined(__APPLE__)
    uint32_t length = sizeof exe;
    if (_NSGetExecutablePath(exe, &length) != 0) exe[0] = 0;
#else
    ssize_t n = readlink("/proc/self/exe", exe, sizeof exe - 1);
    exe[n > 0 ? n : 0] = 0;
#endif
    say(out, "Crash report: %s\n\n", what);
    say(out, "app: %s\ntime: %s\nprocess: %ld (%s)\n", appName, time, (long)getpid(), exe);
}

/* Reads a word of this process's memory without faulting where it is not mapped. */
static int readWord(uintptr_t address, uintptr_t *value) {
#if defined(__APPLE__)
    mach_vm_size_t read = 0;
    return vm_read_overwrite(mach_task_self(), (vm_address_t)address, sizeof *value, (vm_address_t)value, (vm_size_t *)&read) == KERN_SUCCESS && read == sizeof *value;
#else
    struct iovec local = {value, sizeof *value}, remote = {(void *)address, sizeof *value};
    return syscall(SYS_process_vm_readv, getpid(), &local, 1UL, &remote, 1UL, 0UL) == (long)sizeof *value;
#endif
}

static void frameLine(Out *out, int index, void *address) {
    say(out, "    #%-2d %p ", index, address);
    describeAddress(out, address);
    put(out, "\n", 1);
}

static void writeReport(const char *into, const char *what, int crashed) {
    char path[4200];
    mkdir(into, 0755);
    snprintf(path, sizeof path, "%s/report.txt", into);
    static Out out;
    out.used = 0;
    /* A report the program wrote already for this end (a native program's exception, then abort()) is kept and added to. */
    out.file = crashed ? appendTo(path) : -1;
    if (out.file >= 0) {
        say(&out, "\nThen the native crash handler saw: %s\n", what);
    } else {
        out.file = create(path);
        writeHeader(&out, what);
    }
    if (crashed) {
        say(&out, "\nWhat happened: %s at ", signalName(crashSignal));
        describeAddress(&out, crashPc);
        say(&out, "\n  fault address %p\n", crashAddress);
        if (abortReason[0] != 0) say(&out, "  What ended it said: %s\n", abortReason);
        if (crashJumped && crashLink != 0) {
            say(&out, "  A call into memory that holds no code (a null, freed or unloaded function pointer), made from ");
            describeAddress(&out, (void *)crashLink);
            put(&out, "\n", 1);
        }
        if (crashSignal == SIGABRT && runtimeHandlesFaults) say(&out, "  Something called abort(): where the JVM gives up on a crash it saw first, its hs_err file says what that was.\n");
        say(&out, "\nThe thread that crashed, thread %ld:\n", (long)crashThread);
        if (crashJumped || frameCount == 0) {
            /* No unwind information where there is no code, or none read: the caller, then the frame pointers' chain. */
            int index = 0;
            frameLine(&out, index++, crashPc);
            if (crashJumped && crashLink != 0) frameLine(&out, index++, (void *)crashLink);
            uintptr_t fp = crashFp;
            while (index < MAX_FRAMES && fp > crashSp) {
                uintptr_t next, back;
                if (!readWord(fp, &next) || !readWord(fp + sizeof(uintptr_t), &back) || back == 0) break;
                frameLine(&out, index++, (void *)back);
                if (next <= fp || next - fp > (1u << 20)) break;
                fp = next;
            }
        } else {
            for (int i = 0; i < frameCount; i++) frameLine(&out, i, frames[i]);
        }
    }
#if defined(TOOLKIT_CRASH_JNI)
    say(&out, "\nThe Java threads' stacks are in java-threads.txt.\n");
#endif
    writeContext(&out);
    flush(&out);
    if (out.file >= 0) close(out.file);
}

/* The crash in one line at the end of the program's log (toolkit_crash_tell), which the program has open too. */
static void tellCrash(void) {
    if (tellFile[0] == 0) return;
    static Out out;
    out.used = 0;
    out.file = open(tellFile, O_WRONLY | O_APPEND | O_CREAT | O_CLOEXEC, 0644);
    if (out.file < 0) return;
    char time[64];
    logStamp(time, sizeof time);
    say(&out, "%s ERROR the program crashed: %s at ", time, signalName(crashSignal));
    describeAddress(&out, crashPc);
    say(&out, ", fault address %p", crashAddress);
    if (abortReason[0] != 0) say(&out, ", having said: %s", abortReason);
    say(&out, "; its report is in %s\n", tellReports);
    flush(&out);
    close(out.file);
}

static void *reporter(void *unused) {
    (void)unused;
    attachReporter();
    reporterThread = threadId();
    for (;;) {
        char signal;
        if (read(toReporter[0], &signal, 1) != 1) continue;
        char javaFile[4200];
        if (state == 2) {
            writeReport(directory, crashSignal == SIGABRT ? "the process aborted" : "the process crashed", 1);
            tellCrash();
            snprintf(javaFile, sizeof javaFile, "%s/java-threads.txt", directory);
        } else {
            writeReport(requestDirectory, requestReason, 0);
            snprintf(javaFile, sizeof javaFile, "%s/java-threads.txt", requestDirectory);
        }
        char done = 'n';
        if (write(fromReporter[1], &done, 1) != 1) continue;
        writeJavaThreads(javaFile);
        done = 'j';
        if (write(fromReporter[1], &done, 1) != 1) continue;
        /* A report asked for is over only now, whether or not its asker still waits: until then no other may start. */
        __sync_bool_compare_and_swap(&state, 1, 0);
    }
    return NULL;
}

static void awaitReporter(int milliseconds) {
    struct pollfd p = {fromReporter[0], POLLIN, 0};
    if (poll(&p, 1, milliseconds) > 0) {
        char done;
        if (read(fromReporter[0], &done, 1) != 1) return;
    }
}

/* Drops what an earlier report, given up on, told after its asker stopped waiting: the next wait hears only its own. */
static void drainReporter(void) {
    struct pollfd p = {fromReporter[0], POLLIN, 0};
    char stale;
    while (poll(&p, 1, 0) > 0 && read(fromReporter[0], &stale, 1) == 1) {}
}

static long long nowMs(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (long long)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

static int signalIndex(int signal) {
    for (unsigned i = 0; i < SIGNAL_COUNT; i++) if (SIGNALS[i] == signal) return (int)i;
    return -1;
}

/* Lets the handler that was there before, the JVM's, have the signal; with none, the signal's default ends the process. */
static void chain(int signal, siginfo_t *info, void *context) {
    int i = signalIndex(signal);
    struct sigaction *before = &previous[i];
    /* It runs with the signals its own action blocks, as the kernel would have run it; this handler's mask blocks none. */
    if (before->sa_handler != SIG_DFL && before->sa_handler != SIG_IGN) {
        sigset_t mask = before->sa_mask;
        if (!(before->sa_flags & SA_NODEFER)) sigaddset(&mask, signal);
        pthread_sigmask(SIG_BLOCK, &mask, NULL);
    }
    /* SIG_DFL and SIG_IGN first: an action can carry SA_SIGINFO with no handler (macOS's for SIGSEGV), sa_sigaction then null. */
    if (before->sa_handler != SIG_DFL && before->sa_handler != SIG_IGN && (before->sa_flags & SA_SIGINFO)) {
        before->sa_sigaction(signal, info, context);
    } else if (before->sa_handler == SIG_DFL) {
        struct sigaction fallback;
        memset(&fallback, 0, sizeof fallback);
        fallback.sa_handler = SIG_DFL;
        sigaction(signal, &fallback, NULL);
        if (signal == SIGABRT) raise(SIGABRT);
    } else if (before->sa_handler != SIG_IGN) {
        before->sa_handler(signal);
    }
}

/* The stack and frame pointers a signal stopped with, and where a jump into nothing came from: [sp] on x86-64, the link register on ARM. */
static void registersOf(void *context, uintptr_t *sp, uintptr_t *fp, uintptr_t *link) {
    ucontext_t *uc = (ucontext_t *)context;
    *sp = *fp = *link = 0;
#if defined(__APPLE__) && defined(__x86_64__)
    *sp = (uintptr_t)uc->uc_mcontext->__ss.__rsp;
    *fp = (uintptr_t)uc->uc_mcontext->__ss.__rbp;
    if (!readWord(*sp, link)) *link = 0;
#elif defined(__APPLE__) && defined(__aarch64__)
    *sp = (uintptr_t)arm_thread_state64_get_sp(uc->uc_mcontext->__ss);
    *fp = (uintptr_t)arm_thread_state64_get_fp(uc->uc_mcontext->__ss);
    *link = (uintptr_t)arm_thread_state64_get_lr(uc->uc_mcontext->__ss);
#elif defined(__x86_64__)
    *sp = (uintptr_t)uc->uc_mcontext.gregs[REG_RSP];
    *fp = (uintptr_t)uc->uc_mcontext.gregs[REG_RBP];
    /* Read safely: a crash can leave the stack pointer anywhere, and a fault in here would end the process unreported. */
    if (!readWord(*sp, link)) *link = 0;
#elif defined(__aarch64__)
    *sp = (uintptr_t)uc->uc_mcontext.sp;
    *fp = (uintptr_t)uc->uc_mcontext.regs[29];
    *link = (uintptr_t)uc->uc_mcontext.regs[30];
#else
    (void)uc;
#endif
}

/* The instruction a signal stopped at; [known] is 0 on a processor this does not read. */
static void *pcOf(void *context, int *known) {
    ucontext_t *uc = (ucontext_t *)context;
    *known = 1;
#if defined(__APPLE__) && defined(__x86_64__)
    return (void *)uc->uc_mcontext->__ss.__rip;
#elif defined(__APPLE__) && defined(__aarch64__)
    return (void *)arm_thread_state64_get_pc(uc->uc_mcontext->__ss);
#elif defined(__x86_64__)
    return (void *)uc->uc_mcontext.gregs[REG_RIP];
#elif defined(__aarch64__)
    return (void *)uc->uc_mcontext.pc;
#else
    (void)uc;
    *known = 0;
    return NULL;
#endif
}

static void onSignal(int signal, siginfo_t *info, void *context) {
    int known;
    void *pc = pcOf(context, &known);
    /*
     * A jump to memory that holds no code faults at the jump's target, address 0 for a null function pointer: nothing
     * can recover it. macOS reports some such faults as SIGBUS.
     */
    int jumped = (signal == SIGSEGV || signal == SIGBUS) && known && pc == info->si_addr;
    /* With no runtime behind it that handles faults of its own (a native program), every crash signal is one. */
    int fatal = signal == SIGABRT || jumped || !runtimeHandlesFaults;
    ThreadId self = fatal ? threadId() : 0;
    /*
     * The same crash again, on its thread, once reported: the handler chained to returned and the fault ran again
     * (Kotlin/Native's on macOS). With no runtime that handles faults behind it, the signal's default ends the process.
     */
    if (fatal && !runtimeHandlesFaults && reportFinished && self == crashThread) {
        struct sigaction fallback;
        memset(&fallback, 0, sizeof fallback);
        fallback.sa_handler = SIG_DFL;
        sigaction(signal, &fallback, NULL);
        if (signal == SIGABRT) raise(SIGABRT);
        return;
    }
    int claimed = 0;
    if (fatal && self != reporterThread) {
        long long deadline = nowMs() + NATIVE_WAIT_MS + JAVA_WAIT_MS;
        for (;;) {
            if (__sync_bool_compare_and_swap(&state, 0, 2)) {
                claimed = 1;
                break;
            }
            if (state == 2) {
                /* Another thread crashed first: let its report finish before the JVM ends the process for this one. */
                if (self != crashThread) {
                    struct timespec pause = {0, 5 * 1000000};
                    while (nowMs() < deadline && !reportFinished) nanosleep(&pause, NULL);
                }
                break;
            }
            /* A report asked for is being written (state 1): this crash is reported once it is done. */
            if (nowMs() >= deadline) break;
            struct timespec pause = {0, 5 * 1000000};
            nanosleep(&pause, NULL);
        }
    }
    if (claimed) {
        crashSignal = signal;
        crashAddress = info->si_addr;
        crashPc = pc;
        crashJumped = jumped;
        registersOf(context, &crashSp, &crashFp, &crashLink);
        crashThread = self;
        frameCount = unwindInHandler ? backtrace(frames, MAX_FRAMES) : 0;
        drainReporter();
        char go = 'c';
        if (write(toReporter[1], &go, 1) == 1) {
            awaitReporter(NATIVE_WAIT_MS);
            awaitReporter(JAVA_WAIT_MS);
        }
        reportFinished = 1;
    }
    chain(signal, info, context);
}

static int installPlatform(void) {
#if defined(__APPLE__)
    if (pipe(toReporter) != 0 || pipe(fromReporter) != 0) return 0;
    for (int i = 0; i < 2; i++) {
        fcntl(toReporter[i], F_SETFD, FD_CLOEXEC);
        fcntl(fromReporter[i], F_SETFD, FD_CLOEXEC);
    }
    unwindInHandler = 1;
#else
    if (pipe2(toReporter, O_CLOEXEC) != 0 || pipe2(fromReporter, O_CLOEXEC) != 0) return 0;
    int major = 0, minor = 0;
    unwindInHandler = sscanf(gnu_get_libc_version(), "%d.%d", &major, &minor) == 2 && (major > 2 || (major == 2 && minor >= 35));
#endif
    /* backtrace loads its unwinder on first use: here, not in a signal handler. */
    void *warm[4];
    if (unwindInHandler) backtrace(warm, 4);
    pthread_t thread;
    pthread_attr_t attributes;
    pthread_attr_init(&attributes);
    pthread_attr_setdetachstate(&attributes, PTHREAD_CREATE_DETACHED);
    if (pthread_create(&thread, &attributes, reporter, NULL) != 0) return 0;
    pthread_attr_destroy(&attributes);
    /*
     * A stack overflow leaves the handler no stack of its thread's: the installing thread, a native program's main thread,
     * has another to run it on. The JVM gives its threads theirs.
     */
    stack_t now;
    if (!runtimeHandlesFaults && sigaltstack(NULL, &now) == 0 && (now.ss_flags & SS_DISABLE)) {
        static char alternate[128 * 1024];
        stack_t stack;
        memset(&stack, 0, sizeof stack);
        stack.ss_sp = alternate;
        stack.ss_size = sizeof alternate;
        sigaltstack(&stack, NULL);
    }
    for (unsigned i = 0; i < SIGNAL_COUNT; i++) {
        struct sigaction action;
        memset(&action, 0, sizeof action);
        action.sa_sigaction = onSignal;
        action.sa_flags = SA_SIGINFO | SA_ONSTACK | SA_RESTART;
        sigemptyset(&action.sa_mask);
        sigaction(SIGNALS[i], &action, &previous[i]);
    }
    return 1;
}

/* Asks the reporter for a report of the process as it is; the reporter frees the slot once done, even after this gives up waiting. */
static int requestReport(const char *into, const char *reason) {
    /* The one asked for just before frees the slot a moment after its asker went on: this one would lack all but its first file. */
    long long deadline = nowMs() + SLOT_WAIT_MS;
    int was;
    while ((was = __sync_val_compare_and_swap(&state, 0, 1)) != 0) {
        if (was != 1 || nowMs() >= deadline) return 0;
        struct timespec pause = {0, 1000000};
        nanosleep(&pause, NULL);
    }
    snprintf(requestDirectory, sizeof requestDirectory, "%s", into);
    snprintf(requestReason, sizeof requestReason, "%s", reason);
    drainReporter();
    char go = 'r';
    if (write(toReporter[1], &go, 1) == 1) {
        awaitReporter(NATIVE_WAIT_MS);
        awaitReporter(JAVA_WAIT_MS);
    } else {
        __sync_bool_compare_and_swap(&state, 1, 0);
    }
    return 1;
}

static void *crashingThread(void *kind) {
    if ((intptr_t)kind == 2) *(volatile int *)0 = 1;
    void (*volatile nothing)(void) = NULL;
    nothing();
    return NULL;
}

static void crashOnPurpose(int kind) {
    if (kind == 1) {
        void (*volatile nothing)(void) = NULL;
        nothing();
    } else if (kind == 2 || kind == 3) {
        pthread_t thread;
        if (pthread_create(&thread, NULL, crashingThread, (void *)(intptr_t)kind) == 0) pthread_join(thread, NULL);
    } else if (kind == 4) {
        abort();
    }
}

#endif

/* ==================================== The interface ==================================== */

/* Reads the breadcrumbs from [memory], [capacity] bytes in CrashContext's layout, from now on. */
static void adoptBreadcrumbs(const uint8_t *memory, size_t capacity) {
    if (memory == NULL || capacity <= CONTEXT_HEADER) return;
    uint32_t size, count;
    memcpy(&size, memory + 8, 4);
    memcpy(&count, memory + 12, 4);
    if (size <= RECORD_HEADER + RECORD_NAME || (uint64_t)CONTEXT_HEADER + (uint64_t)size * count > capacity) return;
    contextRecordSize = size;
    contextRecords = count;
    contextNow = memory;
}

static int install(const char *into, const char *app, const uint8_t *breadcrumbs, size_t size, int handlesFaults) {
    static int installed;
    if (installed) return 1;
    snprintf(directory, sizeof directory, "%s", into);
    snprintf(appName, sizeof appName, "%s", app);
    runtimeHandlesFaults = handlesFaults;
    adoptBreadcrumbs(breadcrumbs, size);
    if (!installPlatform()) return 0;
    installed = 1;
    return 1;
}

#if defined(TOOLKIT_CRASH_JNI)

static void copyUtf(JNIEnv *env, jstring from, char *to, size_t size) {
    const char *text = (*env)->GetStringUTFChars(env, from, NULL);
    if (text == NULL) {
        to[0] = 0;
        return;
    }
    snprintf(to, size, "%s", text);
    (*env)->ReleaseStringUTFChars(env, from, text);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *loaded, void *reserved) {
    (void)reserved;
    vm = loaded;
    return JNI_VERSION_1_8;
}

static void adoptBuffer(JNIEnv *env, jobject breadcrumbs) {
    if (breadcrumbs == NULL) return;
    const uint8_t *memory = (const uint8_t *)(*env)->GetDirectBufferAddress(env, breadcrumbs);
    jlong capacity = (*env)->GetDirectBufferCapacity(env, breadcrumbs);
    if (capacity > 0) adoptBreadcrumbs(memory, (size_t)capacity);
}

/* Reads the breadcrumbs from [breadcrumbs] from now on: the run ending cleanly moves them out of its file before removing it. */
JNIEXPORT void JNICALL Java_toolkit_crash_NativeCrashHandler_retarget(JNIEnv *env, jclass type, jobject breadcrumbs) {
    (void)type;
    adoptBuffer(env, breadcrumbs);
}

/* Installs the handler, reporting into [into], with [breadcrumbs] (a direct buffer kept for the process's life). */
JNIEXPORT jboolean JNICALL Java_toolkit_crash_NativeCrashHandler_install(JNIEnv *env, jclass type, jstring into, jstring app, jobject breadcrumbs) {
    char target[4096], name[256];
    copyUtf(env, into, target, sizeof target);
    copyUtf(env, app, name, sizeof name);
    if (handlerClass == NULL) {
        handlerClass = (jclass)(*env)->NewGlobalRef(env, type);
        javaThreadsMethod = (*env)->GetStaticMethodID(env, type, "javaThreads", "(Ljava/lang/String;)V");
        if (javaThreadsMethod == NULL) (*env)->ExceptionClear(env);
    }
    const uint8_t *memory = breadcrumbs != NULL ? (const uint8_t *)(*env)->GetDirectBufferAddress(env, breadcrumbs) : NULL;
    jlong capacity = breadcrumbs != NULL ? (*env)->GetDirectBufferCapacity(env, breadcrumbs) : 0;
    return install(target, name, memory, capacity > 0 ? (size_t)capacity : 0, 1) ? JNI_TRUE : JNI_FALSE;
}

/* Has [program], toolkit-dump.exe, write the minidump of a crash from now on. Windows alone. */
JNIEXPORT void JNICALL Java_toolkit_crash_NativeCrashHandler_dumpWith(JNIEnv *env, jclass type, jstring program) {
    (void)type;
#if defined(_WIN32)
    char path[4096];
    copyUtf(env, program, path, sizeof path);
    if (!MultiByteToWideChar(CP_UTF8, 0, path, -1, dumpProgram, 4200)) dumpProgram[0] = 0;
#else
    (void)env;
    (void)program;
#endif
}

/* Writes a report of the process as it is now into [into], for [reason], without ending it: every thread's stack. */
JNIEXPORT jboolean JNICALL Java_toolkit_crash_NativeCrashHandler_report(JNIEnv *env, jclass type, jstring into, jstring reason) {
    (void)type;
    char target[4096], why[1024];
    copyUtf(env, into, target, sizeof target);
    copyUtf(env, reason, why, sizeof why);
    return requestReport(target, why) ? JNI_TRUE : JNI_FALSE;
}

/* The address of toolkit_crash_abort, for a library to call. */
JNIEXPORT jlong JNICALL Java_toolkit_crash_NativeCrashHandler_aborts(JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    return (jlong)(intptr_t)abortSaying;
}

/* Ends the process as a crash of [kind] does, to check reporting: 1 a call through a null function pointer on this thread, 2 a write to address 0 on a native thread, 3 a call through a null function pointer on a native thread, 4 abort(). */
JNIEXPORT void JNICALL Java_toolkit_crash_NativeCrashHandler_crashOnPurpose(JNIEnv *env, jclass type, jint kind) {
    (void)env;
    (void)type;
    crashOnPurpose(kind);
}

#else

int toolkit_crash_install(const char *into, const char *app, const uint8_t *breadcrumbs, size_t size) {
    return install(into, app, breadcrumbs, size, 0);
}

void toolkit_crash_retarget(const uint8_t *breadcrumbs, size_t size) { adoptBreadcrumbs(breadcrumbs, size); }

void toolkit_crash_tell(const char *file, const char *reports) {
    snprintf(tellReports, sizeof tellReports, "%s", reports);
    snprintf(tellFile, sizeof tellFile, "%s", file);
}

int toolkit_crash_report(const char *into, const char *reason) { return requestReport(into, reason); }

void toolkit_crash_on_purpose(int kind) { crashOnPurpose(kind); }

void *toolkit_crash_aborts(void) { return (void *)abortSaying; }

int64_t toolkit_crash_now(void) {
#if defined(_WIN32)
    FILETIME now;
    GetSystemTimeAsFileTime(&now);
    /* 100 ns since 1601. */
    return (int64_t)((((uint64_t)now.dwHighDateTime << 32) | now.dwLowDateTime) / 10000) - 11644473600000LL;
#else
    struct timespec now;
    clock_gettime(CLOCK_REALTIME, &now);
    return (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
#endif
}

#endif

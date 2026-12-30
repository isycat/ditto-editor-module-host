// The single-file launcher for Windows: an app directory (a launcher, its jars and its Java runtime) carried after
// this program's own bytes, so the app ships as one .exe (toolkit.packaging.SingleFile writes it). The first run unpacks
// the directory beside this program, into apps\<name>-<key> in its own directory (never the account's app data), where
// <key> names the directory's contents, and every run
// starts the app from there with this program's arguments, standard handles and working directory, and ends with its exit
// code: the app's Java runs in a second run of this program (java.h), from the directory's launcher's .cfg, so the app's
// windows are this program's on the taskbar; a native program's directory has its library (`<name>.dll`) as its launcher,
// which runs in a second run of this program the same way (program.h). A directory is unpacked where it runs and checked against its key, and its file `.unpacked` is written last, so a run
// never starts a half-written one. Other versions of the same app are removed once nothing runs from them.
//
// The carried data, at the end of the file:
//   payload: u16 n, the launcher's path in the directory (UTF-8, n bytes); then per file: u16 n, its path (UTF-8, '/'
//            between names), i64 its modified time (nanoseconds since 1970, UTC), u64 its length, a u64 for each
//            block of it (BLOCK bytes, the last what is left) of the bytes the block is carried in, then the blocks: each
//            a zstd frame of its bytes where carried in fewer, else its bytes as they are
//   trailer (64 bytes): "MSSINGLE", u64 payload offset, u64 payload size, the key (32 lowercase hex characters: the
//            first 16 bytes of the payload's SHA-256), u32 version, u32 the size of the splash block (0 for none)
//   splash block, just before the payload, where the trailer gives it a size: the app's opening card as it first shows
//            (see "The splash" below)
// All numbers are little-endian.
//
// A companion: another of the app's launchers (the editor's command line beside its window), as a program of its own
// that carries no app. It is this program (built as a console program, TOOLKIT_CONSOLE, where the launcher it starts is
// one) followed by the file name of the app's program beside it (UTF-8), the companion's launcher's path in the app's
// directory (UTF-8), and its trailer (16 bytes): "MSSINGLC", u16 the name's length, u16 the path's length, u32 version. It
// reads the app from that program, unpacks it as that program does, where no run has yet, and starts its own launcher
// there. One program cannot serve both: Windows gives a windowed program no console, so started from a terminal it would
// return at once, its output nowhere the terminal reads, and a console program shows a console window when the person
// double-clicks it. So Windows itself pairs them (java.exe and javaw.exe, devenv.com and devenv.exe).
//
// An app kept in the person's home: where the bytes just before the splash block (the payload, where there is none) end with
// "MSSHOMED", the app unpacks into <home>\<name>\apps (USERPROFILE; HOME on Linux) in place of the apps directory beside
// this program: before the magic, u16 n, and before that the name (UTF-8, n bytes; a directory's own, as `.acme`). So a
// program in a directory that is synced or backed up takes no more there than its own file, and every copy of it, wherever
// it is, shares one directory, in which a start removes the other versions. Only where there is no home to write in, or
// Java could not be given its path (runJava's code page), does it unpack beside itself. What such an app's run leaves:
// its version, its lock while a run is there, its card's times, and what the last ENDS_KEPT bad ends left. The app's first
// start removes what a launcher left in the directory beside this program before (leaveBeside).
// Its removals take only what the launchers name and mark as theirs, never through a link, and never a version whose
// marker a run holds.
//
// The splash: the app's opening card (toolkit.ui.OpeningCard), drawn at the app's build for each interface scale as it
// first shows, and shown by this program before it unpacks or starts anything, so the card is on the screen within
// milliseconds of the person starting the app rather than once Java has started. The app's own card then takes its
// place where it stands (toolkit.shell.LauncherSplash), so the person sees one card throughout.
//   "MSSPLASH", u32 header size, u32 the card's width and height (in the interface's units), u32 n images, then per
//   image 11 u32: its scale (percent), width, height, the bar's track (x, y, width, height, in pixels), the offset
//   (from the block's start) and size of the card with its bar empty, as runs of premultiplied BGRA pixels (see
//   unrun), and of the bar: its track full, then the bar's round right end over the track ((height + 1) / 2 pixels
//   wide), premultiplied BGRA; then u16 n + the options (UTF-8, one per line) with which the app shows no card, so
//   neither does this program; u16 n + the option that runs it off the screen, with which the card shows off every
//   screen, as the app's own card does then; then the pictures. No image decoder is needed, so the splash shows with
//   only the libraries every window loads.

#define WIN32_LEAN_AND_MEAN
#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#include <windows.h>
#include <bcrypt.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>
#include "desktop.h"
#include "zstd/zstd.h"

#define TRAILER 64
#define VERSION 8
#define COMPANION_TRAILER 16
#define PATH_MAX_W 32768
#define CHUNK (1 << 20)
// The bytes of each block a file is carried in: the last block of a file holds what is left.
#define BLOCK ((uint64_t)8 << 20)

/** The splash's window while it shows, and the event set once it shows or cannot: a failure puts it away before it says why. */
static volatile HWND splashWindow = NULL;
static HANDLE splashReady = NULL;

static void fail(const wchar_t *what) {
    if (splashReady != NULL) WaitForSingleObject(splashReady, INFINITE);
    if (splashWindow != NULL) SendMessageW(splashWindow, WM_CLOSE, 0, 0);
    wchar_t message[1024];
    DWORD code = GetLastError();
    wchar_t reason[512] = L"";
    if (code != 0) {
        FormatMessageW(FORMAT_MESSAGE_FROM_SYSTEM | FORMAT_MESSAGE_IGNORE_INSERTS, NULL, code, 0, reason, 512, NULL);
    }
    _snwprintf(message, 1024, L"%ls\n\n%ls", what, reason);
    message[1023] = 0;
    // A run whose output is read (a smoke test, a script) says it there; one started from the desktop in a message box.
    HANDLE err = GetStdHandle(STD_ERROR_HANDLE);
    if (err != NULL && err != INVALID_HANDLE_VALUE && GetFileType(err) != FILE_TYPE_UNKNOWN) {
        char utf8[3072];
        int n = WideCharToMultiByte(CP_UTF8, 0, message, -1, utf8, sizeof(utf8) - 2, NULL, NULL);
        if (n > 0) {
            DWORD written;
            utf8[n - 1] = '\n';
            WriteFile(err, utf8, (DWORD)n, &written, NULL);
        }
    } else {
        MessageBoxW(NULL, message, NULL, MB_OK | MB_ICONERROR);
    }
    ExitProcess(70);
}

static int readAt(HANDLE file, uint64_t at, void *into, DWORD size) {
    OVERLAPPED where = {0};
    where.Offset = (DWORD)at;
    where.OffsetHigh = (DWORD)(at >> 32);
    DWORD read = 0;
    return ReadFile(file, into, size, &read, &where) && read == size;
}

static uint16_t u16(const unsigned char *p) { return (uint16_t)(p[0] | (p[1] << 8)); }

static uint32_t u32(const unsigned char *p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }

static uint64_t u64(const unsigned char *p) { return (uint64_t)u32(p) | ((uint64_t)u32(p + 4) << 32); }

static void *allocate(size_t bytes) {
    void *memory = HeapAlloc(GetProcessHeap(), 0, bytes);
    if (memory == NULL) fail(L"The launcher ran out of memory starting this app.");
    return memory;
}

/** [utf8] of [n] bytes as a path under [base] ('/' made '\'), into [out] of PATH_MAX_W; 0 where it would leave [base]. */
static int under(const wchar_t *base, const char *utf8, int n, wchar_t *out) {
    size_t length = wcslen(base);
    if (n <= 0 || length + 2 >= PATH_MAX_W) return 0;
    wcscpy(out, base);
    out[length++] = L'\\';
    int written = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, utf8, n, out + length, (int)(PATH_MAX_W - length - 1));
    if (written <= 0) return 0;
    out[length + written] = 0;
    for (wchar_t *c = out + length; *c; c++) {
        if (*c == L'/') *c = L'\\';
    }
    // Nothing outside the directory: no drive, no root, no empty name, no "." or "..".
    const wchar_t *relative = out + length;
    if (relative[0] == L'\\' || wcschr(relative, L':') != NULL) return 0;
    for (const wchar_t *c = relative; *c; c++) {
        if (c != relative && c[-1] != L'\\') continue;
        if (c[0] == L'\\') return 0;
        if (c[0] == L'.' && (c[1] == 0 || c[1] == L'\\')) return 0;
        if (c[0] == L'.' && c[1] == L'.' && (c[2] == 0 || c[2] == L'\\')) return 0;
    }
    return relative[wcslen(relative) - 1] != L'\\';
}

/**
 * [path], a \\?\ path, as a plain one, which a program is started by and Java reads: `\\?\C:\...` as `C:\...`, and
 * `\\?\UNC\server\...` as `\\server\...`. A new string, never freed: the few made live as long as this program.
 */
static wchar_t *plain(const wchar_t *path) {
    wchar_t *out = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    if (wcsncmp(path, L"\\\\?\\UNC\\", 8) == 0) _snwprintf(out, PATH_MAX_W, L"\\%ls", path + 7);
    else _snwprintf(out, PATH_MAX_W, L"%ls", wcsncmp(path, L"\\\\?\\", 4) == 0 ? path + 4 : path);
    out[PATH_MAX_W - 1] = 0;
    return out;
}

/** Makes every directory above [path], a \\?\ path. */
static void parents(wchar_t *path) {
    for (wchar_t *c = path + 7; *c; c++) {
        if (*c == L'\\') {
            *c = 0;
            CreateDirectoryW(path, NULL);
            *c = L'\\';
        }
    }
}

/**
 * Whether [found] is a link to somewhere else (a symbolic link, a junction), rather than a file or directory itself. One a
 * syncing program keeps (OneDrive) is a reparse point too, but the thing itself.
 */
static int isLink(const WIN32_FIND_DATAW *found) {
    return (found->dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT) != 0 && (found->dwReserved0 & 0x20000000) != 0;
}

/** Whether [path] is a directory itself, not a link to one. */
static int isDirectory(const wchar_t *path) {
    WIN32_FIND_DATAW found;
    HANDLE one = FindFirstFileExW(path, FindExInfoBasic, &found, FindExSearchNameMatch, NULL, 0);
    if (one == INVALID_HANDLE_VALUE) return 0;
    FindClose(one);
    return (found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) != 0 && !isLink(&found);
}

/** Deletes [path] and all in it, read-only files too; whether it went. Links are removed, never followed. */
static int removeTree(const wchar_t *path) {
    if (!isDirectory(path)) return RemoveDirectoryW(path) != 0;
    wchar_t *child = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(child, PATH_MAX_W, L"%ls\\*", path);
    child[PATH_MAX_W - 1] = 0;
    WIN32_FIND_DATAW found;
    HANDLE each = FindFirstFileExW(child, FindExInfoBasic, &found, FindExSearchNameMatch, NULL, FIND_FIRST_EX_LARGE_FETCH);
    if (each != INVALID_HANDLE_VALUE) {
        do {
            if (wcscmp(found.cFileName, L".") == 0 || wcscmp(found.cFileName, L"..") == 0) continue;
            _snwprintf(child, PATH_MAX_W, L"%ls\\%ls", path, found.cFileName);
            child[PATH_MAX_W - 1] = 0;
            if (found.dwFileAttributes & FILE_ATTRIBUTE_READONLY) SetFileAttributesW(child, found.dwFileAttributes & ~FILE_ATTRIBUTE_READONLY);
            if ((found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) && !isLink(&found)) {
                removeTree(child);
            } else if (found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) {
                RemoveDirectoryW(child);
            } else {
                DeleteFileW(child);
            }
        } while (FindNextFileW(each, &found));
        FindClose(each);
    }
    HeapFree(GetProcessHeap(), 0, child);
    return RemoveDirectoryW(path) != 0;
}

static void damaged(const wchar_t *partial, const wchar_t *why) {
    removeTree(partial);
    SetLastError(0);
    fail(why);
}

/** The SHA-256 digest of [size] bytes of a file from [offset], worked out on a thread of its own while the files are written. */
typedef struct {
    HANDLE file;
    uint64_t offset, size;
    int done;
    unsigned char digest[32];
} Digest;

static ULONGLONG now(void);

/** When unpack()'s steps ended, as now() counts, for the start report (reportStart): 0 for one that did not come. */
static struct { ULONGLONG listed, written, hashed; } steps;

/** What the writers spent, summed over them, as now() counts, for the start report: creating, reading, decompressing,
 * writing and closing files, and when the largest file was done. */
static struct { volatile LONG64 create, read, decode, write, close; ULONGLONG largest; } spent;

/** The payload's largest file, by its index in the files listed, whose end the start report gives. */
static LONG largestEntry = -1;

static DWORD WINAPI digestThread(LPVOID argument) {
    Digest *d = (Digest *)argument;
    BCRYPT_ALG_HANDLE sha = NULL;
    BCRYPT_HASH_HANDLE hash = NULL;
    if (BCryptOpenAlgorithmProvider(&sha, BCRYPT_SHA256_ALGORITHM, NULL, 0) != 0) return 0;
    if (BCryptCreateHash(sha, &hash, NULL, 0, NULL, 0, 0) != 0) {
        BCryptCloseAlgorithmProvider(sha, 0);
        return 0;
    }
    unsigned char *buffer = (unsigned char *)VirtualAlloc(NULL, CHUNK, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    int read = buffer != NULL;
    for (uint64_t at = d->offset, end = d->offset + d->size; read && at < end;) {
        DWORD part = end - at < CHUNK ? (DWORD)(end - at) : CHUNK;
        read = readAt(d->file, at, buffer, part) && BCryptHashData(hash, buffer, part, 0) == 0;
        at += part;
    }
    d->done = read && BCryptFinishHash(hash, d->digest, sizeof(d->digest), 0) == 0;
    steps.hashed = now();
    BCryptDestroyHash(hash);
    BCryptCloseAlgorithmProvider(sha, 0);
    if (buffer != NULL) VirtualFree(buffer, 0, MEM_RELEASE);
    return 0;
}

/**
 * A file of the payload to write: where it goes and its time, and, where it is carried in more than one block, the file
 * this program made for it ([out]) and how many of its blocks are [written].
 */
typedef struct {
    wchar_t *path;
    FILETIME modified;
    HANDLE out;
    uint64_t blocks;
    volatile LONG64 written;
} Entry;

/**
 * A block of a file to write: its [length] bytes at [offset] in the file, carried in [stored] bytes at [at] in this
 * program's file, a zstd frame of them where fewer. A file of one block, or none, is one piece written whole.
 */
typedef struct {
    LONG entry;
    uint64_t at, stored, offset, length;
} Piece;

/** The files' blocks, written by [Writers] threads side by side, each taking the next block not yet taken. */
typedef struct {
    HANDLE self;
    Entry *entries;
    Piece *pieces;
    LONG count;
    volatile LONG next;
    // The first failure: 1, the file ends early; 2, a file could not be written (with Windows' [code]).
    volatile LONG failed;
    DWORD code;
    // A large file's blocks are written in their order, each once the one before it is ([turn]).
    SRWLOCK order;
    CONDITION_VARIABLE turn;
} Writers;

/** Largest first, so no thread is left writing a large file alone at the end; a file's blocks in their order. */
static int byLength(const void *a, const void *b) {
    const Piece *x = (const Piece *)a, *y = (const Piece *)b;
    if (x->length != y->length) return x->length < y->length ? 1 : -1;
    if (x->entry != y->entry) return x->entry < y->entry ? -1 : 1;
    return x->offset < y->offset ? -1 : x->offset > y->offset;
}

static void failing(Writers *w, LONG why, DWORD code) {
    AcquireSRWLockExclusive(&w->order);
    if (InterlockedCompareExchange(&w->failed, why, 0) == 0) w->code = code;
    ReleaseSRWLockExclusive(&w->order);
    // A writer waiting on a block before its own stops too.
    WakeAllConditionVariable(&w->turn);
}

/** [size] bytes of [from] written at the end of [out]: 1, or 0 with Windows' error. */
static int writeOut(HANDLE out, const unsigned char *from, uint64_t size) {
    for (uint64_t done = 0; done < size;) {
        DWORD part = size - done < CHUNK ? (DWORD)(size - done) : CHUNK, written = 0;
        if (!WriteFile(out, from + done, part, &written, NULL) || written != part) return 0;
        done += part;
    }
    return 1;
}

static DWORD WINAPI writeThread(LPVOID argument) {
    Writers *w = (Writers *)argument;
    // Its own handle on the very file the digest reads (not opened again by name, which another file may have taken):
    // reads on one synchronous handle wait on each other.
    HANDLE self = ReOpenFile(w->self, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, FILE_FLAG_SEQUENTIAL_SCAN);
    // A block as carried, and as made: decompressed whole, then written.
    unsigned char *carried = (unsigned char *)VirtualAlloc(NULL, 2 * BLOCK, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    unsigned char *made = carried == NULL ? NULL : carried + BLOCK;
    ZSTD_DCtx *zstd = ZSTD_createDCtx();
    if (self == INVALID_HANDLE_VALUE || carried == NULL || zstd == NULL) failing(w, 2, GetLastError());
    ULONGLONG create = 0, read = 0, decode = 0, write = 0, close = 0, t;
    for (LONG i; w->failed == 0 && (i = InterlockedIncrement(&w->next) - 1) < w->count;) {
        Piece *p = &w->pieces[i];
        Entry *e = &w->entries[p->entry];
        t = now();
        int got = readAt(self, p->at, carried, (DWORD)p->stored);
        read += now() - t;
        if (!got) {
            failing(w, 1, 0);
            break;
        }
        const unsigned char *bytes = carried;
        if (p->stored != p->length) {
            t = now();
            size_t n = ZSTD_decompressDCtx(zstd, made, BLOCK, carried, (size_t)p->stored);
            decode += now() - t;
            if (ZSTD_isError(n) || n != p->length) {
                failing(w, 1, 0);
                break;
            }
            bytes = made;
        }
        if (e->blocks <= 1) {
            t = now();
            HANDLE out = CreateFileW(e->path, GENERIC_WRITE, 0, NULL, CREATE_NEW, FILE_ATTRIBUTE_NORMAL | FILE_FLAG_SEQUENTIAL_SCAN, NULL);
            create += now() - t;
            if (out == INVALID_HANDLE_VALUE) {
                failing(w, 2, GetLastError());
                break;
            }
            // The file's own modified time, which the class archive made against it checks.
            t = now();
            if (!writeOut(out, bytes, p->length) || !SetFileTime(out, NULL, NULL, &e->modified)) failing(w, 2, GetLastError());
            write += now() - t;
            t = now();
            CloseHandle(out);
            ULONGLONG done = now();
            close += done - t;
            if (p->entry == largestEntry) spent.largest = done;
            continue;
        }
        // A block of a large file: written once the blocks before it are, so the file grows from its start (NTFS fills
        // what a write skips with zeros first).
        uint64_t block = p->offset / BLOCK;
        AcquireSRWLockExclusive(&w->order);
        while (w->failed == 0 && (uint64_t)e->written != block) SleepConditionVariableSRW(&w->turn, &w->order, INFINITE, 0);
        ReleaseSRWLockExclusive(&w->order);
        if (w->failed != 0) break;
        int last = block + 1 == e->blocks;
        t = now();
        if (!writeOut(e->out, bytes, p->length) || (last && !SetFileTime(e->out, NULL, NULL, &e->modified))) failing(w, 2, GetLastError());
        write += now() - t;
        if (last) {
            t = now();
            CloseHandle(e->out);
            close += now() - t;
            e->out = NULL;
        }
        AcquireSRWLockExclusive(&w->order);
        e->written++;
        ReleaseSRWLockExclusive(&w->order);
        WakeAllConditionVariable(&w->turn);
        if (last && p->entry == largestEntry) spent.largest = now();
    }
    InterlockedAdd64(&spent.create, (LONG64)create);
    InterlockedAdd64(&spent.read, (LONG64)read);
    InterlockedAdd64(&spent.decode, (LONG64)decode);
    InterlockedAdd64(&spent.write, (LONG64)write);
    InterlockedAdd64(&spent.close, (LONG64)close);
    if (zstd != NULL) ZSTD_freeDCtx(zstd);
    if (carried != NULL) VirtualFree(carried, 0, MEM_RELEASE);
    if (self != INVALID_HANDLE_VALUE) CloseHandle(self);
    return 0;
}

/** Closes the files of more blocks than one that a failure left open, before what was unpacked is removed. */
static void closeAll(Entry *entries, LONG count) {
    for (LONG i = 0; i < count; i++) {
        if (entries[i].out != NULL) CloseHandle(entries[i].out);
        entries[i].out = NULL;
    }
}

/** [damaged], with the files listed so far closed first: Windows removes no file a handle holds open. */
static void refused(Entry *entries, LONG count, const wchar_t *partial, const wchar_t *why) {
    closeAll(entries, count);
    damaged(partial, why);
}

/**
 * Unpacks the payload of [file], this program's file, at [offset] of [size] into the new directory [into], and
 * checks its bytes against [key], the first 16 bytes of their SHA-256 digest: a file that was cut short or changed on its
 * way is refused, and nothing of it is left behind. The files are written side by side, largest first, by a thread for
 * each processor up to 8: each file written waits on the disk and on what Windows does as a file closes (its antivirus
 * scan), which one writer pays file after file (a copy of the payload with 8 writers took 2.8 times less than with one).
 * Each file is carried in blocks of BLOCK bytes, each a zstd frame where that was smaller as the payload was written,
 * decompressed as it is written; the blocks of a large file are decompressed side by side too, so no one file keeps a
 * thread writing alone at the end (a 178 MB class cache did, half the unpack's time). The digest is worked out on a
 * thread of its own as the files are written, over the same bytes as they are carried.
 */
static void unpack(HANDLE file, uint64_t offset, uint64_t size, const wchar_t *key, const wchar_t *into) {
    if (!CreateDirectoryW(into, NULL)) fail(L"The launcher could not make the directory it unpacks this app into.");
    Digest digest = {file, offset, size, 0, {0}};
    HANDLE hashing = CreateThread(NULL, 0, digestThread, &digest, 0, NULL);
    char *name = (char *)allocate(65536);
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    LONG room = 1024, count = 0, pieceRoom = 1024, pieces = 0;
    uint64_t largest = 0;
    Entry *entries = (Entry *)allocate(room * sizeof(Entry));
    Piece *piece = (Piece *)allocate(pieceRoom * sizeof(Piece));
    uint64_t storedRoom = 64;
    unsigned char *stored = (unsigned char *)allocate(storedRoom * 8);
    uint64_t at = offset, end = offset + size;
    unsigned char head[18];
    if (!readAt(file, at, head, 2) || !readAt(file, at + 2, name, u16(head))) damaged(into, L"This app's file is damaged: it ends early.");
    at += 2 + u16(head);
    // The files and their directories, in the payload's order: the directories made here, before any file is written,
    // and a file of more blocks than one made too, for its blocks' writers to write into.
    while (at < end) {
        if (end - at < 18 || !readAt(file, at, head, 2)) refused(entries, count, into, L"This app's file is damaged: it ends early.");
        uint16_t n = u16(head);
        if (n > end - at - 18 || !readAt(file, at + 2, name, n) || !readAt(file, at + 2 + n, head + 2, 16)) refused(entries, count, into, L"This app's file is damaged: it ends early.");
        // Nanoseconds since 1970 as Windows' 100 ns ticks since 1601: whole, as the JVM's class cache checks a jar by
        // the very ticks it was made against (HotSpot's os::stat on Windows), and a millisecond less never matches.
        uint64_t ticks = (uint64_t)((int64_t)u64(head + 2) / 100 + 116444736000000000LL);
        uint64_t length = u64(head + 10);
        at += 2 + n + 16;
        uint64_t blocks = length / BLOCK + (length % BLOCK != 0);
        if (blocks > (end - at) / 8 || blocks * 8 > 0xFFFFFFFFu) refused(entries, count, into, L"This app's file is damaged: a file in it runs past its end.");
        if (blocks > storedRoom) {
            storedRoom = blocks;
            unsigned char *more = (unsigned char *)HeapReAlloc(GetProcessHeap(), 0, stored, (SIZE_T)(storedRoom * 8));
            if (more == NULL) refused(entries, count, into, L"The launcher ran out of memory unpacking this app.");
            stored = more;
        }
        if (blocks > 0 && !readAt(file, at, stored, (DWORD)(blocks * 8))) refused(entries, count, into, L"This app's file is damaged: it ends early.");
        at += blocks * 8;
        if (!under(into, name, n, path)) refused(entries, count, into, L"This app's file is damaged: it names a file outside its directory.");
        parents(path);
        if (count == room) {
            room *= 2;
            Entry *more = (Entry *)HeapReAlloc(GetProcessHeap(), 0, entries, room * sizeof(Entry));
            if (more == NULL) refused(entries, count, into, L"The launcher ran out of memory unpacking this app.");
            entries = more;
        }
        size_t chars = wcslen(path) + 1;
        Entry *e = &entries[count++];
        e->out = NULL;
        e->path = (wchar_t *)HeapAlloc(GetProcessHeap(), 0, chars * sizeof(wchar_t));
        if (e->path == NULL) refused(entries, count, into, L"The launcher ran out of memory unpacking this app.");
        memcpy(e->path, path, chars * sizeof(wchar_t));
        e->modified.dwLowDateTime = (DWORD)ticks;
        e->modified.dwHighDateTime = (DWORD)(ticks >> 32);
        e->blocks = blocks;
        e->written = 0;
        if (largestEntry < 0 || length > largest) {
            largestEntry = count - 1;
            largest = length;
        }
        if (blocks > 1) {
            e->out = CreateFileW(e->path, GENERIC_WRITE, 0, NULL, CREATE_NEW, FILE_ATTRIBUTE_NORMAL | FILE_FLAG_SEQUENTIAL_SCAN, NULL);
            if (e->out == INVALID_HANDLE_VALUE) {
                DWORD code = GetLastError();
                e->out = NULL;
                closeAll(entries, count);
                removeTree(into);
                SetLastError(code);
                fail(L"The launcher could not write a file of this app where it unpacks it: is the disk full?");
            }
        }
        // Each block, or the empty file's one piece; a block carried in as many bytes as it has goes as it is.
        for (uint64_t b = 0; b < (blocks == 0 ? 1 : blocks); b++) {
            uint64_t part = blocks == 0 ? 0 : b + 1 < blocks ? BLOCK : length - b * BLOCK;
            uint64_t carried = blocks == 0 ? 0 : u64(stored + 8 * b);
            if (carried > end - at || (carried == 0) != (part == 0) || carried > part) refused(entries, count, into, L"This app's file is damaged: a file in it runs past its end.");
            if (pieces == pieceRoom) {
                pieceRoom *= 2;
                Piece *more = (Piece *)HeapReAlloc(GetProcessHeap(), 0, piece, pieceRoom * sizeof(Piece));
                if (more == NULL) refused(entries, count, into, L"The launcher ran out of memory unpacking this app.");
                piece = more;
            }
            piece[pieces++] = (Piece){count - 1, at, carried, b * BLOCK, part};
            at += carried;
        }
    }
    // Largest first, so no thread is left writing a large file alone at the end; a large file's blocks side by side.
    qsort(piece, (size_t)pieces, sizeof(Piece), byLength);
    steps.listed = now();
    Writers writers = {file, entries, piece, pieces, 0, 0, 0, SRWLOCK_INIT, CONDITION_VARIABLE_INIT};
    SYSTEM_INFO system;
    GetSystemInfo(&system);
    DWORD threads = system.dwNumberOfProcessors < 1 ? 1 : system.dwNumberOfProcessors > 8 ? 8 : system.dwNumberOfProcessors;
    HANDLE started[8];
    DWORD running = 0;
    for (DWORD i = 0; i < threads; i++) {
        HANDLE t = CreateThread(NULL, 0, writeThread, &writers, 0, NULL);
        if (t != NULL) started[running++] = t;
    }
    if (running == 0) writeThread(&writers);
    else WaitForMultipleObjects(running, started, TRUE, INFINITE);
    for (DWORD i = 0; i < running; i++) CloseHandle(started[i]);
    steps.written = now();
    if (hashing != NULL) {
        WaitForSingleObject(hashing, INFINITE);
        CloseHandle(hashing);
    } else {
        digestThread(&digest);
    }
    closeAll(entries, count);
    if (writers.failed == 1) damaged(into, L"This app's file is damaged: it ends early.");
    if (writers.failed != 0) {
        removeTree(into);
        SetLastError(writers.code);
        fail(L"The launcher could not write a file of this app where it unpacks it: is the disk full?");
    }
    if (!digest.done) damaged(into, L"The launcher could not check this app's file: Windows' SHA-256 is not available, or the file ends early.");
    static const wchar_t hex[] = L"0123456789abcdef";
    for (int i = 0; i < 16; i++) {
        if (key[2 * i] != hex[digest.digest[i] >> 4] || key[2 * i + 1] != hex[digest.digest[i] & 15]) damaged(into, L"This app's file is damaged: its contents are not those it was made with.");
    }
    for (LONG i = 0; i < count; i++) HeapFree(GetProcessHeap(), 0, entries[i].path);
    HeapFree(GetProcessHeap(), 0, entries);
    HeapFree(GetProcessHeap(), 0, piece);
    HeapFree(GetProcessHeap(), 0, stored);
    HeapFree(GetProcessHeap(), 0, name);
    HeapFree(GetProcessHeap(), 0, path);
}

/**
 * Opens the file [path], made where it is not there, for [access], shared with every other run. A file another run just
 * deleted refuses to be opened until the last handle on it closes (a scanner's may be): tried again for [patience] ms.
 */
static HANDLE opened(const wchar_t *path, DWORD access, DWORD patience) {
    ULONGLONG until = GetTickCount64() + patience;
    for (;;) {
        HANDLE file = CreateFileW(path, access, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
        DWORD why = GetLastError();
        if (file != INVALID_HANDLE_VALUE) return file;
        if ((why != ERROR_ACCESS_DENIED && why != ERROR_SHARING_VIOLATION && why != ERROR_DELETE_PENDING) || GetTickCount64() >= until) return file;
        Sleep(10);
    }
}

/**
 * Opens [directory]'s run marker, <directory>.running beside it, and locks it: [exclusive] to remove the directory (0 where a
 * run holds it), else shared, which every run holds until its app ends. Windows lets a directory be renamed and most of
 * it deleted while a program runs from it, so the marker, not the directory, says whether one does.
 */
static HANDLE marker(const wchar_t *directory, int exclusive) {
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(path, PATH_MAX_W, L"%ls.running", directory);
    path[PATH_MAX_W - 1] = 0;
    // With leave to delete it, which dropMarker needs: without, markers of removed versions were left behind for good.
    HANDLE file = opened(path, GENERIC_READ | GENERIC_WRITE | DELETE, exclusive ? 0 : 2000);
    HeapFree(GetProcessHeap(), 0, path);
    if (file == INVALID_HANDLE_VALUE) return NULL;
    OVERLAPPED whole = {0};
    if (!LockFileEx(file, exclusive ? LOCKFILE_EXCLUSIVE_LOCK | LOCKFILE_FAIL_IMMEDIATELY : 0, 0, 1, 0, &whole)) {
        CloseHandle(file);
        return NULL;
    }
    return file;
}

/** Deletes a marker [file] this run holds exclusively, and closes it. */
static void dropMarker(HANDLE file) {
    FILE_DISPOSITION_INFO gone = {TRUE};
    SetFileInformationByHandle(file, FileDispositionInfo, &gone, sizeof(gone));
    CloseHandle(file);
}

/**
 * What follows <name>-<32 hex> in [found], a name in the apps directory: "" for a version's directory, ".running" for its
 * marker; NULL where it is not named so, as another app whose name starts with this one's.
 */
static const wchar_t *afterKey(const wchar_t *found, const wchar_t *name) {
    size_t prefix = wcslen(name) + 1;
    if (wcslen(found) < prefix + 32 || _wcsnicmp(found, name, prefix - 1) != 0 || found[prefix - 1] != L'-') return NULL;
    const wchar_t *key = found + prefix;
    for (int i = 0; i < 32; i++) {
        if (!((key[i] >= L'0' && key[i] <= L'9') || (key[i] >= L'a' && key[i] <= L'f'))) return NULL;
    }
    return key[32] == 0 || key[32] == L'.' ? key + 32 : NULL;
}

/** Whether [suffix] is of a directory a stopped unpack or removal left: .<process>.partial or .<process>.removing, as the launchers name them. */
static int leftUnfinished(const wchar_t *suffix) {
    if (suffix[0] != L'.' || suffix[1] < L'0' || suffix[1] > L'9') return 0;
    const wchar_t *end = suffix + 1;
    while (*end >= L'0' && *end <= L'9') end++;
    return wcscmp(end, L".partial") == 0 || wcscmp(end, L".removing") == 0;
}

/**
 * Removes [base]\<name>-<key> directories other than [keep]: other versions of this app no run holds (their markers), and
 * directories a stopped unpack or removal left. Each is renamed aside before it is deleted, so a directory is either whole in
 * its place or gone. The caller holds the app's lock, so no run is between choosing a directory and marking it. With no
 * [keep] every version goes, but only one marked as unpacked. A link is never the launcher's: it stays.
 */
static void removeOthers(const wchar_t *base, const wchar_t *name, const wchar_t *keep) {
    wchar_t *pattern = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *aside = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(pattern, PATH_MAX_W, L"%ls\\%ls-*", base, name);
    pattern[PATH_MAX_W - 1] = 0;
    size_t keepLength = keep == NULL ? 0 : wcslen(keep);
    WIN32_FIND_DATAW found;
    HANDLE each = FindFirstFileExW(pattern, FindExInfoBasic, &found, FindExSearchNameMatch, NULL, 0);
    if (each != INVALID_HANDLE_VALUE) {
        do {
            const wchar_t *suffix = afterKey(found.cFileName, name);
            if (suffix == NULL || isLink(&found)) continue;
            int own = keep != NULL && _wcsnicmp(found.cFileName, keep, keepLength) == 0;
            _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", base, found.cFileName);
            path[PATH_MAX_W - 1] = 0;
            int directory = (found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) != 0;
            if (suffix[0] == L'.') {
                if (directory) {
                    // What a stopped unpack or removal left, of this version or another: every unpack and removal
                    // runs under the app's lock, which this run holds, so none is under way.
                    if (leftUnfinished(suffix)) removeTree(path);
                } else if (!own) {
                    // Another version's marker whose directory is gone, once no run holds it.
                    wchar_t *dot = wcsrchr(path, L'.');
                    if (dot != NULL && _wcsicmp(dot, L".running") == 0) {
                        *dot = 0;
                        if (GetFileAttributesW(path) == INVALID_FILE_ATTRIBUTES) {
                            HANDLE held = marker(path, 1);
                            if (held != NULL) dropMarker(held);
                        }
                    }
                }
                continue;
            }
            if (own || !directory) continue;
            if (keep == NULL) {
                _snwprintf(aside, PATH_MAX_W, L"%ls\\.unpacked", path);
                aside[PATH_MAX_W - 1] = 0;
                if (GetFileAttributesW(aside) == INVALID_FILE_ATTRIBUTES) continue;
            }
            HANDLE held = marker(path, 1);
            if (held == NULL) continue;
            _snwprintf(aside, PATH_MAX_W, L"%ls.%lu.removing", path, GetCurrentProcessId());
            aside[PATH_MAX_W - 1] = 0;
            if (MoveFileExW(path, aside, 0)) {
                removeTree(aside);
                dropMarker(held);
            } else {
                CloseHandle(held);
            }
        } while (FindNextFileW(each, &found));
        FindClose(each);
    }
    HeapFree(GetProcessHeap(), 0, pattern);
    HeapFree(GetProcessHeap(), 0, path);
    HeapFree(GetProcessHeap(), 0, aside);
}

// ---- An app kept in the person's home ----

#define HOME_FOOT 10
/** How many of an app's last bad ends keep what they left (their records, crash logs, minidumps and heap dumps). */
#define ENDS_KEPT 5

/** The directory in the person's home the app's file names, from the block that ends at [end] in [self], into [out] of 256; 0 where it names none. */
static int readHome(HANDLE self, uint64_t end, wchar_t *out) {
    unsigned char foot[HOME_FOOT];
    char name[255];
    if (end < HOME_FOOT || !readAt(self, end - HOME_FOOT, foot, HOME_FOOT) || memcmp(foot + 2, "MSSHOMED", 8) != 0) return 0;
    uint16_t n = u16(foot);
    int length = 0;
    if (n > 0 && n <= sizeof(name) && end >= (uint64_t)HOME_FOOT + n && readAt(self, end - HOME_FOOT - n, name, n)) {
        length = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, name, n, out, 255);
    }
    if (length <= 0) fail(L"This app's file is damaged: it names no directory for the home.");
    out[length] = 0;
    if ((int)wcslen(out) != length || wcspbrk(out, L"\\/:*?\"<>|") != NULL || wcscmp(out, L".") == 0 || wcscmp(out, L"..") == 0) fail(L"This app's file is damaged: it names a directory outside the home.");
    return 1;
}

/** [path], a whole path, as a \\?\ path, so no file under it is too long a path for Windows, into [out]; 0 where it is no drive's or share's. */
static int extended(const wchar_t *path, wchar_t *out) {
    if (wcsncmp(path, L"\\\\?\\", 4) == 0) _snwprintf(out, PATH_MAX_W, L"%ls", path);
    else if (path[0] == L'\\' && path[1] == L'\\') _snwprintf(out, PATH_MAX_W, L"\\\\?\\UNC%ls", path + 1);
    else if (path[0] != 0 && path[1] == L':' && path[2] == L'\\') _snwprintf(out, PATH_MAX_W, L"\\\\?\\%ls", path);
    else return 0;
    out[PATH_MAX_W - 1] = 0;
    return 1;
}

/** Whether Java can be given [path]: every character of it is one of the system's code page's, which runJava passes it in. */
static int inJavasCodePage(const wchar_t *path) {
    if (GetACP() == CP_UTF8) return 1;
    BOOL replaced = FALSE;
    return WideCharToMultiByte(CP_ACP, WC_NO_BEST_FIT_CHARS, path, -1, NULL, 0, NULL, &replaced) > 0 && !replaced;
}

/** Makes the directory [path], a \\?\ path, and those above it, again where another run's end removed an empty one meanwhile; whether it is there. */
static int keptDirectories(const wchar_t *path) {
    wchar_t *each = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(each, PATH_MAX_W, L"%ls\\x", path);
    each[PATH_MAX_W - 1] = 0;
    DWORD is = INVALID_FILE_ATTRIBUTES;
    for (int i = 0; i < 100 && is == INVALID_FILE_ATTRIBUTES; i++) {
        if (i > 0) Sleep(10);
        parents(each);
        is = GetFileAttributesW(path);
    }
    HeapFree(GetProcessHeap(), 0, each);
    return is != INVALID_FILE_ATTRIBUTES && (is & FILE_ATTRIBUTE_DIRECTORY) != 0;
}

/**
 * The apps directory in [name] in the person's home, made where it is not there, into [out]; 0 where there is no home to
 * write in, or [java] could not be given its path.
 */
static int homeBase(const wchar_t *name, int java, wchar_t *out) {
    wchar_t *home = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t)), *whole = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    DWORD n = GetEnvironmentVariableW(L"USERPROFILE", home, PATH_MAX_W);
    int found = 0;
    if (n > 2 && n < PATH_MAX_W && (n = GetFullPathNameW(home, PATH_MAX_W, whole, NULL)) > 0 && n < PATH_MAX_W - 512 && (!java || inJavasCodePage(whole))) {
        if (whole[n - 1] == L'\\') whole[n - 1] = 0;
        DWORD is = GetFileAttributesW(whole);
        if (is != INVALID_FILE_ATTRIBUTES && (is & FILE_ATTRIBUTE_DIRECTORY) != 0 && extended(whole, home)) {
            _snwprintf(out, PATH_MAX_W, L"%ls\\%ls\\apps", home, name);
            out[PATH_MAX_W - 1] = 0;
            found = keptDirectories(out);
        }
    }
    HeapFree(GetProcessHeap(), 0, home);
    HeapFree(GetProcessHeap(), 0, whole);
    return found;
}

/** Whether [one] and [other] are the same directory; 1 too where that cannot be told. */
static int same(const wchar_t *one, const wchar_t *other) {
    const wchar_t *paths[2] = {one, other};
    BY_HANDLE_FILE_INFORMATION is[2];
    for (int i = 0; i < 2; i++) {
        HANDLE directory = CreateFileW(paths[i], 0, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS, NULL);
        if (directory == INVALID_HANDLE_VALUE) return 1;
        BOOL told = GetFileInformationByHandle(directory, &is[i]);
        CloseHandle(directory);
        if (!told) return 1;
    }
    return is[0].dwVolumeSerialNumber == is[1].dwVolumeSerialNumber && is[0].nFileIndexHigh == is[1].nFileIndexHigh && is[0].nFileIndexLow == is[1].nFileIndexLow;
}

/** Removes the directory [path] where it is empty, and no link. */
static void removeEmpty(const wchar_t *path) {
    if (isDirectory(path)) RemoveDirectoryW(path);
}

/** Takes the lock whose file [lock] is, for [patience] ms; whether it did. */
static int locked(HANDLE lock, DWORD patience) {
    ULONGLONG until = GetTickCount64() + patience;
    OVERLAPPED whole = {0};
    while (!LockFileEx(lock, LOCKFILE_EXCLUSIVE_LOCK | LOCKFILE_FAIL_IMMEDIATELY, 0, 1, 0, &whole)) {
        if (GetTickCount64() >= until) return 0;
        Sleep(20);
    }
    return 1;
}

/**
 * Deletes the app's lock [path], which the caller has let go, where no other run has it open: opened by this one alone,
 * so none waits on a file that is no longer the lock.
 */
static void dropLock(const wchar_t *path) {
    HANDLE lock = CreateFileW(path, DELETE, 0, NULL, OPEN_EXISTING, FILE_FLAG_DELETE_ON_CLOSE | FILE_FLAG_OPEN_REPARSE_POINT, NULL);
    if (lock != INVALID_HANDLE_VALUE) CloseHandle(lock);
}

/** Removes the markers of [name]'s versions in [base] no run holds; whether a run holds one. The caller holds the app's lock. */
static int dropMarkers(const wchar_t *base, const wchar_t *name) {
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(path, PATH_MAX_W, L"%ls\\%ls-*", base, name);
    path[PATH_MAX_W - 1] = 0;
    int running = 0;
    WIN32_FIND_DATAW found;
    HANDLE each = FindFirstFileExW(path, FindExInfoBasic, &found, FindExSearchNameMatch, NULL, 0);
    if (each == INVALID_HANDLE_VALUE) running = GetLastError() != ERROR_FILE_NOT_FOUND;
    else {
        do {
            const wchar_t *suffix = afterKey(found.cFileName, name);
            if (suffix == NULL || _wcsicmp(suffix, L".running") != 0 || (found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY)) continue;
            _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", base, found.cFileName);
            path[PATH_MAX_W - 1] = 0;
            HANDLE held = CreateFileW(path, GENERIC_READ | GENERIC_WRITE | DELETE, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_FLAG_OPEN_REPARSE_POINT, NULL);
            if (held != INVALID_HANDLE_VALUE && locked(held, 0)) {
                dropMarker(held);
                continue;
            }
            // One that cannot be opened may be a run's.
            running = 1;
            if (held != INVALID_HANDLE_VALUE) CloseHandle(held);
        } while (FindNextFileW(each, &found));
        FindClose(each);
    }
    HeapFree(GetProcessHeap(), 0, path);
    return running;
}

/** A file a run left in launches\<name>: of the run [end], and when it was written. */
typedef struct {
    wchar_t *file;
    LONGLONG pid, app, end;
    int ofApp, running;
    ULONGLONG written;
} Left;

/** Whether the process [pid] runs. */
static int runs(LONGLONG pid) {
    HANDLE process = OpenProcess(SYNCHRONIZE, FALSE, (DWORD)pid);
    // One this program may not look at runs.
    if (process == NULL) return GetLastError() != ERROR_INVALID_PARAMETER;
    int running = WaitForSingleObject(process, 0) == WAIT_TIMEOUT;
    CloseHandle(process);
    return running;
}

/** The process [file] is named after, as the launcher (its record) or the JVM ([ofApp]: its crash log, its heap dump) names what a run leaves; 0 for any other file. */
static LONGLONG leftBy(const wchar_t *file, int *ofApp) {
    static const wchar_t *const before[] = {L"", L"", L"", L"hs_err_pid", L"java_pid"};
    static const wchar_t *const after[] = {L".txt", L".stderr.txt", L".dmp", L".log", L".hprof"};
    for (int i = 0; i < 5; i++) {
        size_t skip = wcslen(before[i]);
        if (wcsncmp(file, before[i], skip) != 0 || file[skip] < L'1' || file[skip] > L'9') continue;
        wchar_t *end;
        ULONGLONG pid = _wcstoui64(file + skip, &end, 10);
        if (pid > 0xFFFFFFFFu || wcscmp(end, after[i]) != 0) continue;
        *ofApp = i >= 3;
        return (LONGLONG)pid;
    }
    return 0;
}

/** Whether the file [path] is a launcher's record, and the app's process it names into [app]. */
static int isRecord(const wchar_t *path, LONGLONG *app) {
    char text[1025] = {0};
    HANDLE file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) return 0;
    DWORD read = 0;
    if (!ReadFile(file, text, sizeof(text) - 1, &read, NULL)) read = 0;
    CloseHandle(file);
    text[read] = 0;
    if (strncmp(text, "launcher record", 15) != 0) return 0;
    const char *named = strstr(text, "\napp process: ");
    *app = named == NULL ? 0 : (LONGLONG)strtoul(named + 14, NULL, 10);
    return 1;
}

/**
 * Of what runs of the app that ended badly left in [records], keeps the last [kept] ends' and removes the others': only the
 * files the launcher and the JVM name so, and none of a run that still runs, but for [ended], this one, once it has ended.
 */
static void tidyRecords(const wchar_t *records, int kept, LONGLONG ended) {
    if (!isDirectory(records)) return;
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(path, PATH_MAX_W, L"%ls\\*", records);
    path[PATH_MAX_W - 1] = 0;
    Left *left = (Left *)allocate(64 * sizeof(Left));
    size_t count = 0, room = 64;
    WIN32_FIND_DATAW found;
    HANDLE each = FindFirstFileExW(path, FindExInfoBasic, &found, FindExSearchNameMatch, NULL, 0);
    if (each != INVALID_HANDLE_VALUE) {
        do {
            int ofApp = 0;
            LONGLONG pid = leftBy(found.cFileName, &ofApp), app = 0;
            if (pid == 0 || (found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) || isLink(&found)) continue;
            _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", records, found.cFileName);
            path[PATH_MAX_W - 1] = 0;
            if (wcscmp(wcschr(found.cFileName, L'.'), L".txt") == 0 && !isRecord(path, &app)) continue;
            if (count == room) {
                Left *more = (Left *)HeapReAlloc(GetProcessHeap(), 0, left, 2 * room * sizeof(Left));
                if (more == NULL) break;
                left = more;
                room *= 2;
            }
            size_t chars = wcslen(found.cFileName) + 1;
            wchar_t *file = (wchar_t *)allocate(chars * sizeof(wchar_t));
            memcpy(file, found.cFileName, chars * sizeof(wchar_t));
            left[count++] = (Left){file, pid, app, pid, ofApp, pid != ended && runs(pid),
                ((ULONGLONG)found.ftLastWriteTime.dwHighDateTime << 32) | found.ftLastWriteTime.dwLowDateTime};
        } while (FindNextFileW(each, &found));
        FindClose(each);
    }
    // What the JVM left is of the run whose record names the JVM's process; with no record, of an end of its own.
    for (size_t i = 0; i < count; i++) {
        if (!left[i].ofApp) continue;
        left[i].end = -left[i].pid;
        for (size_t j = 0; j < count; j++) if (left[j].app == left[i].pid) left[i].end = left[j].pid;
    }
    // Each end is as new as the last file it left, and runs where any of them says so.
    for (size_t i = 0; i < count; i++) {
        for (size_t j = 0; j < count; j++) {
            if (left[j].end != left[i].end) continue;
            if (left[j].written > left[i].written) left[i].written = left[j].written;
            if (left[j].running) left[i].running = 1;
        }
    }
    for (size_t i = 0; i < count; i++) {
        if (left[i].running) continue;
        int newer = 0;
        for (size_t j = 0; j < count; j++) {
            int first = 1;
            for (size_t k = 0; k < j && first; k++) first = left[k].end != left[j].end;
            if (first && !left[j].running && (left[j].written > left[i].written || (left[j].written == left[i].written && left[j].end > left[i].end))) newer++;
        }
        if (newer < kept) continue;
        _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", records, left[i].file);
        path[PATH_MAX_W - 1] = 0;
        DeleteFileW(path);
    }
    for (size_t i = 0; i < count; i++) HeapFree(GetProcessHeap(), 0, left[i].file);
    HeapFree(GetProcessHeap(), 0, left);
    HeapFree(GetProcessHeap(), 0, path);
}

/** [tidyRecords] in [base]'s launches\<name>, where launches is no link. */
static void tidyLaunches(const wchar_t *base, const wchar_t *name, int kept, LONGLONG ended) {
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(path, PATH_MAX_W, L"%ls\\launches", base);
    path[PATH_MAX_W - 1] = 0;
    if (isDirectory(path)) {
        _snwprintf(path, PATH_MAX_W, L"%ls\\launches\\%ls", base, name);
        path[PATH_MAX_W - 1] = 0;
        tidyRecords(path, kept, ended);
    }
    HeapFree(GetProcessHeap(), 0, path);
}

/** Removes [base]'s launches\<name> and temp\<name> where they are empty, and the directories they are in. */
static void removeEmptied(const wchar_t *base, const wchar_t *name) {
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    static const wchar_t *const in[] = {L"launches", L"temp"};
    for (int i = 0; i < 2; i++) {
        _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", base, in[i]);
        path[PATH_MAX_W - 1] = 0;
        if (!isDirectory(path)) continue;
        _snwprintf(path, PATH_MAX_W, L"%ls\\%ls\\%ls", base, in[i], name);
        path[PATH_MAX_W - 1] = 0;
        removeEmpty(path);
        _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", base, in[i]);
        path[PATH_MAX_W - 1] = 0;
        removeEmpty(path);
    }
    HeapFree(GetProcessHeap(), 0, path);
}

/** As the app's run ends, leaves [base] with its version and what the last few bad ends left, unless another run is there. */
static void tidyEnd(const wchar_t *base, const wchar_t *name, const wchar_t *lockPath) {
    HANDLE lock = opened(lockPath, GENERIC_READ | GENERIC_WRITE, 1000);
    if (lock == INVALID_HANDLE_VALUE) return;
    // Another run that starts or ends holds the lock: one that ends does so for a moment, one that starts tidies as it ends.
    if (!locked(lock, 1000)) {
        CloseHandle(lock);
        return;
    }
    tidyLaunches(base, name, ENDS_KEPT, GetCurrentProcessId());
    int running = dropMarkers(base, name);
    if (!running) removeEmptied(base, name);
    CloseHandle(lock);
    if (!running) dropLock(lockPath);
}

/**
 * Removes what a launcher left in [old], the apps directory beside this program, before the app was kept in the home
 * ([base]): this app's versions marked as unpacked, its lock, its card's times and its runs' records, once no run is
 * there, then the directory where it is empty. What the app itself kept there (its cache, its crash reports, its temporary
 * files) stays.
 */
static void leaveBeside(const wchar_t *old, const wchar_t *base, const wchar_t *name) {
    if (!isDirectory(old) || same(old, base)) return;
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t)), *lockPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(lockPath, PATH_MAX_W, L"%ls\\%ls.lock", old, name);
    lockPath[PATH_MAX_W - 1] = 0;
    // With no lock no launcher of this app was there; with one held, one starts there now, and the next start comes back.
    HANDLE lock = CreateFileW(lockPath, GENERIC_READ | GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_FLAG_OPEN_REPARSE_POINT, NULL);
    if (lock != INVALID_HANDLE_VALUE && locked(lock, 0)) {
        removeOthers(old, name, NULL);
        int running = dropMarkers(old, name), left = 0;
        if (!running) {
            tidyLaunches(old, name, 0, 0);
            removeEmptied(old, name);
            static const wchar_t *const emptied[] = {L"crashes", L"cache"};
            for (int i = 0; i < 2; i++) {
                _snwprintf(path, PATH_MAX_W, L"%ls\\%ls", old, emptied[i]);
                path[PATH_MAX_W - 1] = 0;
                removeEmpty(path);
            }
            _snwprintf(path, PATH_MAX_W, L"%ls\\%ls.opening", old, name);
            path[PATH_MAX_W - 1] = 0;
            DeleteFileW(path);
            // The lock stays with a version that could not go, for the next start.
            _snwprintf(path, PATH_MAX_W, L"%ls\\%ls-*", old, name);
            path[PATH_MAX_W - 1] = 0;
            WIN32_FIND_DATAW found;
            HANDLE each = FindFirstFileExW(path, FindExInfoBasic, &found, FindExSearchNameMatch, NULL, 0);
            if (each != INVALID_HANDLE_VALUE) {
                do left |= afterKey(found.cFileName, name) != NULL;
                while (FindNextFileW(each, &found));
                FindClose(each);
            }
        }
        CloseHandle(lock);
        lock = INVALID_HANDLE_VALUE;
        if (!running && !left) {
            dropLock(lockPath);
            removeEmpty(old);
        }
    }
    if (lock != INVALID_HANDLE_VALUE) CloseHandle(lock);
    HeapFree(GetProcessHeap(), 0, path);
    HeapFree(GetProcessHeap(), 0, lockPath);
}

// ---- The splash ----

// The app's claim (toolkit.shell.LauncherSplash): a pipe of one instance, named for this run alone, which the app's JVM
// connects to as it starts. The first to connect is the app: what it starts in turn inherits the pipe's name, but finds
// it taken. Over it the app says when its card is on the screen ("close <the card's window>\n"), and the splash goes,
// under the card; where the pipe ends with nothing said (the app ended, or handed over to a run of its own), the
// splash goes too. Nothing else puts the splash away while the app runs.

/** Reads the app's one line from [pipe], once it connects, and puts the splash away under the window it names. */
static DWORD WINAPI claimThread(LPVOID argument) {
    HANDLE pipe = (HANDLE)argument;
    HWND card = NULL;
    if (ConnectNamedPipe(pipe, NULL) || GetLastError() == ERROR_PIPE_CONNECTED) {
        char line[64];
        int n = 0;
        for (;;) {
            char c;
            DWORD got = 0;
            if (!ReadFile(pipe, &c, 1, &got, NULL) || got == 0) break;
            if (c == '\n') {
                line[n] = 0;
                if (strncmp(line, "close ", 6) == 0) card = (HWND)(uintptr_t)_strtoui64(line + 6, NULL, 10);
                break;
            }
            if (n < (int)sizeof(line) - 1) line[n++] = c;
        }
    }
    if (splashReady != NULL) WaitForSingleObject(splashReady, INFINITE);
    HWND shown = splashWindow;
    if (shown != NULL) {
        if (card != NULL && IsWindow(card)) SetWindowPos(shown, card, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        PostMessageW(shown, WM_CLOSE, 0, 0);
    }
    CloseHandle(pipe);
    return 0;
}

/**
 * Makes the app's claim, named into [name] (room for 96 characters), and waits for it on a thread of its own; 0 where it
 * cannot be made, and the app then has no splash to take.
 */
static int startClaim(wchar_t *name) {
    unsigned char random[8];
    if (BCryptGenRandom(NULL, random, sizeof(random), BCRYPT_USE_SYSTEM_PREFERRED_RNG) != 0) return 0;
    unsigned long long tag = 0;
    for (int i = 0; i < 8; i++) tag = (tag << 8) | random[i];
    _snwprintf(name, 96, L"\\\\.\\pipe\\toolkit-splash-%lu-%016llx", GetCurrentProcessId(), tag);
    name[95] = 0;
    // One instance, made first by this run, read only, for this machine's programs: none other can take its place.
    HANDLE pipe = CreateNamedPipeW(name, PIPE_ACCESS_INBOUND | FILE_FLAG_FIRST_PIPE_INSTANCE,
        PIPE_TYPE_BYTE | PIPE_READMODE_BYTE | PIPE_WAIT | PIPE_REJECT_REMOTE_CLIENTS, 1, 0, 64, 0, NULL);
    if (pipe == INVALID_HANDLE_VALUE) return 0;
    HANDLE thread = CreateThread(NULL, 0, claimThread, pipe, 0, NULL);
    if (thread == NULL) {
        CloseHandle(pipe);
        return 0;
    }
    CloseHandle(thread);
    return 1;
}

#define SPLASH_HEADER 24
#define SPLASH_IMAGE 44
#define SPLASH_CLASS L"toolkit.splash"
typedef BOOL(WINAPI *DpiAwareness)(DPI_AWARENESS_CONTEXT);
typedef DPI_AWARENESS_CONTEXT(WINAPI *ThreadDpiAwareness)(void);
typedef BOOL(WINAPI *SameDpiAwareness)(DPI_AWARENESS_CONTEXT, DPI_AWARENESS_CONTEXT);
typedef UINT(WINAPI *WindowDpi)(HWND);

/** [name] in user32, which every Windows program has loaded; NULL where this Windows has none. */
static FARPROC user32(const char *name) {
    HMODULE module = GetModuleHandleW(L"user32.dll");
    return module == NULL ? NULL : GetProcAddress(module, name);
}

/** How far through the first step the bar goes by time alone, as the app's card (OpeningCard.TIMED_MOST). */
#define TIMED_MOST 0.9
/** Off every screen, as the app's card runs off the screen (OffScreen.AT). */
#define OFF_SCREEN (-20000)

typedef struct {
    // Given by the main thread before the splash's thread starts.
    /** This program's own file, the splash block's place in it, and its header, read. */
    HANDLE file;
    uint64_t at;
    uint32_t size, count;
    unsigned char *header;
    uint32_t cardWidth, cardHeight;
    int offScreen;
    /** The private desktop the app runs on off the screen (desktop.h), which the splash shows on too; NULL on the person's. */
    HDESK desktop;
    /** The first step's share of the bar and how long it took last, in milliseconds (0: not known). */
    double share, expected;
    /** When this program started, as a FILETIME. */
    ULONGLONG launched;
    // Set by the splash's thread before [ready].
    HANDLE ready;
    HWND window;
    ULONGLONG shown;
    // Its picture: with the bar empty, with it full, and as it shows, premultiplied BGRA, [w] by [h].
    uint32_t *emptyPixels, *fullPixels, *pixels;
    int w, h, x, y, fill;
    uint32_t bx, by, bw, bh;
    /** The bar's round right end over the track, [ends] pixels wide and the bar's height. */
    uint32_t *endPixels, ends;
    HDC dc;
} Splash;

static ULONGLONG now(void) {
    FILETIME at;
    GetSystemTimePreciseAsFileTime(&at);
    return ((ULONGLONG)at.dwHighDateTime << 32) | at.dwLowDateTime;
}

/** [at] in milliseconds after [launched], both as now() counts, or -1 where [at] never came. */
static double after(ULONGLONG launched, ULONGLONG at) { return at == 0 ? -1 : (double)((LONGLONG)(at - launched)) / 10000.0; }

/**
 * Where TOOLKIT_START_REPORT names a file (a measurement of starts asks for it), adds a line to it of when this run's
 * steps came, in milliseconds after the person started it (-1 for one that did not): its splash shown, its directory's
 * unpacking begun and done (and within it its files listed, written and checked, and its largest file done), and the app
 * started; then what the writers spent creating, reading, decompressing, writing and closing files, summed. Nothing otherwise.
 */
static void reportStart(ULONGLONG launched, ULONGLONG shown, ULONGLONG unpacking, ULONGLONG unpacked) {
    wchar_t file[PATH_MAX_W];
    DWORD n = GetEnvironmentVariableW(L"TOOLKIT_START_REPORT", file, PATH_MAX_W);
    if (n == 0 || n >= PATH_MAX_W) return;
    HANDLE out = CreateFileW(file, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (out == INVALID_HANDLE_VALUE) return;
    char line[512];
    int length = snprintf(line, sizeof(line),
        "splash %.1f unpack %.1f %.1f listed %.1f written %.1f hashed %.1f largest %.1f start %.1f"
        " writers create %.1f read %.1f decode %.1f write %.1f close %.1f\r\n",
        after(launched, shown), after(launched, unpacking), after(launched, unpacked),
        after(launched, steps.listed), after(launched, steps.written), after(launched, steps.hashed), after(launched, spent.largest),
        after(launched, now()), spent.create / 10000.0, spent.read / 10000.0, spent.decode / 10000.0, spent.write / 10000.0,
        spent.close / 10000.0);
    DWORD written = 0;
    if (length > 0) WriteFile(out, line, (DWORD)length, &written, NULL);
    CloseHandle(out);
}

/**
 * [n] pixels from [data] of [size] bytes, as toolkit.packaging.SingleFile packs a card's picture: runs, each a u32 whose
 * top bit says it repeats the one pixel after it (its other bits) times, else is followed by that many pixels; 0 where
 * the runs do not make exactly [n] pixels.
 */
static int unrun(const unsigned char *data, uint32_t size, uint32_t *out, uint32_t n) {
    uint32_t at = 0, made = 0;
    while (at + 4 <= size) {
        uint32_t run = u32(data + at), length = run & 0x7FFFFFFF;
        at += 4;
        if (length > n - made) return 0;
        if (run & 0x80000000) {
            if (at + 4 > size) return 0;
            uint32_t pixel = u32(data + at);
            at += 4;
            for (uint32_t i = 0; i < length; i++) out[made++] = pixel;
        } else {
            if ((uint64_t)length * 4 > size - at) return 0;
            for (uint32_t i = 0; i < length; i++, at += 4) out[made++] = u32(data + at);
        }
    }
    return at == size && made == n;
}

/**
 * [from], [fw] by [fh], made [tw] by [th]: each pixel the average of what it covers, weighed by how much of each it
 * covers. For a screen scale the app drew no card for, from the nearest larger (or, past the largest, the largest).
 */
static uint32_t *resized(const uint32_t *from, int fw, int fh, int tw, int th) {
    uint32_t *out = (uint32_t *)allocate((size_t)tw * th * 4);
    double sx = (double)fw / tw, sy = (double)fh / th;
    for (int y = 0; y < th; y++) {
        double top = y * sy, bottom = top + sy;
        for (int x = 0; x < tw; x++) {
            double left = x * sx, right = left + sx, sum[4] = {0, 0, 0, 0};
            for (int v = (int)top; v < fh && v < bottom; v++) {
                double hy = (v + 1 < bottom ? v + 1 : bottom) - (v > top ? v : top);
                for (int u = (int)left; u < fw && u < right; u++) {
                    double weight = hy * ((u + 1 < right ? u + 1 : right) - (u > left ? u : left));
                    uint32_t p = from[(size_t)v * fw + u];
                    for (int c = 0; c < 4; c++) sum[c] += weight * ((p >> (8 * c)) & 255);
                }
            }
            uint32_t pixel = 0;
            for (int c = 0; c < 4; c++) {
                double value = sum[c] / (sx * sy) + 0.5;
                pixel |= (uint32_t)(value > 255 ? 255 : value) << (8 * c);
            }
            out[(size_t)y * tw + x] = pixel;
        }
    }
    return out;
}

/** The splash's picture with the bar [fill] pixels long, as the app's card draws it (none at 0), put on the screen. */
static void drawBar(Splash *s, int fill) {
    s->fill = fill;
    int w = s->w;
    for (uint32_t y = s->by; y < s->by + s->bh; y++) {
        memcpy(s->pixels + (size_t)y * w + s->bx, s->emptyPixels + (size_t)y * w + s->bx, (size_t)s->bw * 4);
    }
    if (fill > 0) {
        // The bar as the full picture has it, then its round right end as the app's card draws it over the track.
        int end = fill - (int)s->ends;
        for (uint32_t y = s->by; y < s->by + s->bh; y++) {
            size_t row = (size_t)y * w + s->bx;
            if (end > 0) memcpy(s->pixels + row, s->fullPixels + row, (size_t)end * 4);
            for (uint32_t c = 0; c < s->ends; c++) {
                if (end + (int)c >= 0) s->pixels[row + end + c] = s->endPixels[(size_t)(y - s->by) * s->ends + c];
            }
        }
    }
    POINT origin = {0, 0}, at = {s->x, s->y};
    SIZE size = {s->w, s->h};
    BLENDFUNCTION blend = {AC_SRC_OVER, 0, 255, AC_SRC_ALPHA};
    UpdateLayeredWindow(s->window, NULL, &at, &size, s->dc, &origin, 0, &blend, ULW_ALPHA);
}

/** How long the bar is now: the app's card's rule (OpeningCard.tick), by the time since this program started. */
static int barNow(Splash *s) {
    if (s->expected <= 0 || s->share <= 0) return 0;
    double within = (double)(now() - s->launched) / 10000.0 / s->expected;
    if (within > TIMED_MOST) within = TIMED_MOST;
    double length = s->bw * s->share * within;
    if (length <= 0) return 0;
    return length < s->bh ? (int)s->bh : (int)(length + 0.5);
}

static LRESULT CALLBACK splashEvents(HWND window, UINT message, WPARAM w, LPARAM l) {
    Splash *s = (Splash *)GetWindowLongPtrW(window, GWLP_USERDATA);
    switch (message) {
    case WM_TIMER:
        if (s != NULL && s->pixels != NULL) {
            int fill = barNow(s);
            if (fill != s->fill) drawBar(s, fill);
        }
        return 0;
    case WM_CLOSE:
        DestroyWindow(window);
        return 0;
    case WM_DESTROY:
        splashWindow = NULL;
        PostQuitMessage(0);
        return 0;
    case WM_MOUSEACTIVATE:
        return MA_NOACTIVATE;
    }
    return DefWindowProcW(window, message, w, l);
}

/**
 * Reads the card [image] describes, [cw] by [ch] pixels, into [s]'s pictures at [s]'s size: the card with its bar
 * empty, with the bar's track full, and the bar's round right end. Whether it could.
 */
static int readCard(Splash *s, const unsigned char *image, int cw, int ch) {
    uint64_t bx = u32(image + 12), by = u32(image + 16), bw = u32(image + 20), bh = u32(image + 24);
    uint64_t cardAt = u32(image + 28), cardSize = u32(image + 32), barAt = u32(image + 36), barSize = u32(image + 40);
    uint64_t ends = (bh + 1) / 2;
    if (cw <= 0 || ch <= 0 || cw > 16384 || ch > 16384 || bh == 0 || bw < 2 * ends) return 0;
    if (bx + bw > (uint64_t)cw || by + bh > (uint64_t)ch || barSize != (bw + ends) * bh * 4) return 0;
    if (cardAt + cardSize > s->size || barAt + barSize > s->size) return 0;
    unsigned char *packed = (unsigned char *)allocate(cardSize > barSize ? cardSize : barSize);
    uint32_t *empty = (uint32_t *)allocate((size_t)cw * ch * 4);
    uint32_t *full = (uint32_t *)allocate((size_t)cw * ch * 4);
    uint32_t *end = (uint32_t *)allocate(ends * bh * 4);
    int read = readAt(s->file, s->at + cardAt, packed, (DWORD)cardSize) && unrun(packed, (uint32_t)cardSize, empty, (uint32_t)(cw * ch));
    if (read) {
        memcpy(full, empty, (size_t)cw * ch * 4);
        read = readAt(s->file, s->at + barAt, packed, (DWORD)barSize);
        for (uint64_t y = 0; read && y < bh; y++) {
            memcpy(full + (by + y) * cw + bx, packed + y * bw * 4, bw * 4);
            memcpy(end + y * ends, packed + bw * bh * 4 + y * ends * 4, ends * 4);
        }
    }
    HeapFree(GetProcessHeap(), 0, packed);
    if (!read) return 0;
    if (cw == s->w && ch == s->h) {
        s->emptyPixels = empty;
        s->fullPixels = full;
        s->endPixels = end;
        s->bx = (uint32_t)bx, s->by = (uint32_t)by, s->bw = (uint32_t)bw, s->bh = (uint32_t)bh, s->ends = (uint32_t)ends;
    } else {
        s->emptyPixels = resized(empty, cw, ch, s->w, s->h);
        s->fullPixels = resized(full, cw, ch, s->w, s->h);
        s->bx = (uint32_t)MulDiv((int)bx, s->w, cw);
        s->by = (uint32_t)MulDiv((int)by, s->h, ch);
        s->bw = (uint32_t)MulDiv((int)bw, s->w, cw);
        s->bh = (uint32_t)MulDiv((int)bh, s->h, ch);
        s->ends = (s->bh + 1) / 2;
        s->endPixels = s->bh == 0 ? NULL : resized(end, (int)ends, (int)bh, (int)s->ends, (int)s->bh);
        HeapFree(GetProcessHeap(), 0, empty);
        HeapFree(GetProcessHeap(), 0, full);
        HeapFree(GetProcessHeap(), 0, end);
    }
    return s->bh > 0 && s->endPixels != NULL;
}

/**
 * The splash's thread: makes its window on the main screen, draws the card for that screen's scale, shows it in the
 * middle of the screen's free area, where the app's card opens (or off every screen), without taking the focus, moves
 * its bar on, and ends once the app's card has taken its place (it is sent WM_CLOSE). [ready] is set once it shows,
 * or once it cannot. Only Windows' user and GDI libraries, which every window loads: nothing else to load first.
 */
static DWORD WINAPI splashThread(LPVOID argument) {
    Splash *s = (Splash *)argument;
    // On the app's desktop, before the thread has a window: the app's card takes the splash's place there.
    if (s->desktop != NULL && !SetThreadDesktop(s->desktop)) goto gone;
    WNDCLASSEXW type = {0};
    type.cbSize = sizeof(type);
    type.lpfnWndProc = splashEvents;
    type.hInstance = GetModuleHandleW(NULL);
    type.lpszClassName = SPLASH_CLASS;
    type.hCursor = LoadCursorW(NULL, IDC_APPSTARTING);
    if (!RegisterClassExW(&type)) goto gone;
    // A tool window: no taskbar button of its own, as the app's card has none. Made at the main screen's corner, so it
    // reads that screen's scale and free area, as the app's card does.
    s->window = CreateWindowExW(WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE, SPLASH_CLASS, L"", WS_POPUP,
                                0, 0, 1, 1, NULL, NULL, type.hInstance, NULL);
    if (s->window == NULL) goto gone;
    WindowDpi windowDpi = (WindowDpi)(void *)user32("GetDpiForWindow");
    UINT dpi = windowDpi == NULL ? 0 : windowDpi(s->window);
    MONITORINFO info = {0};
    info.cbSize = sizeof(info);
    if (dpi == 0 || !GetMonitorInfoW(MonitorFromWindow(s->window, MONITOR_DEFAULTTOPRIMARY), &info)) goto gone;
    s->w = MulDiv((int)s->cardWidth, (int)dpi, 96);
    s->h = MulDiv((int)s->cardHeight, (int)dpi, 96);
    s->x = s->offScreen ? OFF_SCREEN : (info.rcWork.left + info.rcWork.right - s->w) / 2;
    s->y = s->offScreen ? OFF_SCREEN : (info.rcWork.top + info.rcWork.bottom - s->h) / 2;

    // The card drawn for this scale; else the nearest larger, made smaller; else the largest.
    const unsigned char *chosen = NULL;
    for (uint32_t i = 0; i < s->count; i++) {
        const unsigned char *image = s->header + SPLASH_HEADER + i * SPLASH_IMAGE;
        int width = (int)u32(image + 4);
        if (chosen == NULL) {
            chosen = image;
            continue;
        }
        int best = (int)u32(chosen + 4);
        if ((width >= s->w && (best < s->w || width < best)) || (best < s->w && width > best)) chosen = image;
    }
    if (chosen == NULL || !readCard(s, chosen, (int)u32(chosen + 4), (int)u32(chosen + 8))) goto gone;

    BITMAPINFO bitmap = {0};
    bitmap.bmiHeader.biSize = sizeof(bitmap.bmiHeader);
    bitmap.bmiHeader.biWidth = s->w;
    bitmap.bmiHeader.biHeight = -s->h;
    bitmap.bmiHeader.biPlanes = 1;
    bitmap.bmiHeader.biBitCount = 32;
    bitmap.bmiHeader.biCompression = BI_RGB;
    s->dc = CreateCompatibleDC(NULL);
    void *bits = NULL;
    HBITMAP picture = s->dc == NULL ? NULL : CreateDIBSection(s->dc, &bitmap, DIB_RGB_COLORS, &bits, NULL, 0);
    if (picture == NULL) goto gone;
    SelectObject(s->dc, picture);
    memcpy(bits, s->emptyPixels, (size_t)s->w * s->h * 4);
    s->pixels = (uint32_t *)bits;
    SetWindowLongPtrW(s->window, GWLP_USERDATA, (LONG_PTR)s);
    drawBar(s, barNow(s));
    ShowWindow(s->window, SW_SHOWNOACTIVATE);
    s->shown = now();
    splashWindow = s->window;
    SetEvent(s->ready);
    SetTimer(s->window, 1, 15, NULL);
    MSG message;
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    return 0;
gone:
    if (s->window != NULL) DestroyWindow(s->window);
    s->window = NULL;
    SetEvent(s->ready);
    return 0;
}

static const wchar_t *arguments(void);

/** Adds [c] to [argument], [*made] long, while it has room; whether it had. */
static int append(wchar_t *argument, int *made, wchar_t c) {
    if (*made >= 255) return 0;
    argument[(*made)++] = c;
    return 1;
}

/**
 * Whether [option] (UTF-8, [n] bytes) is one of this program's arguments, as Windows' rules split its command line:
 * spaces and tabs between arguments, quotes around one with spaces in it, backslashes before a quote halved.
 */
static int given(const char *option, int n) {
    if (n <= 0 || n > 255) return 0;
    wchar_t wide[256], argument[256];
    int length = MultiByteToWideChar(CP_UTF8, 0, option, n, wide, 255);
    if (length <= 0) return 0;
    wide[length] = 0;
    const wchar_t *c = arguments();
    while (*c) {
        int made = 0, quoted = 0, fits = 1;
        while (*c && (quoted || (*c != L' ' && *c != L'\t'))) {
            int slashes = 0;
            while (*c == L'\\') {
                slashes++;
                c++;
            }
            if (*c == L'"') {
                for (int i = 0; i < slashes / 2; i++) fits &= append(argument, &made, L'\\');
                if (slashes % 2) {
                    fits &= append(argument, &made, L'"');
                } else if (quoted && c[1] == L'"') {
                    fits &= append(argument, &made, L'"');
                    c++;
                } else {
                    quoted = !quoted;
                }
                c++;
            } else {
                for (int i = 0; i < slashes; i++) fits &= append(argument, &made, L'\\');
                if (*c && (quoted || (*c != L' ' && *c != L'\t'))) fits &= append(argument, &made, *c++);
            }
        }
        argument[made] = 0;
        if (fits && wcscmp(argument, wide) == 0) return 1;
        while (*c == L' ' || *c == L'\t') c++;
    }
    return 0;
}

/**
 * Whether this run is given the option the splash block of [size] bytes at [at] in [self] names as the one that runs the
 * app off the screen: such a run starts on a private desktop (desktop.h), whether or not its card shows.
 */
static int offScreenGiven(HANDLE self, uint64_t at, uint32_t size) {
    if (size < SPLASH_HEADER) return 0;
    unsigned char head[SPLASH_HEADER];
    if (!readAt(self, at, head, SPLASH_HEADER) || memcmp(head, "MSSPLASH", 8) != 0) return 0;
    uint32_t headerSize = u32(head + 8);
    if (headerSize < SPLASH_HEADER || headerSize > size || headerSize > (1 << 20)) return 0;
    unsigned char *header = (unsigned char *)allocate(headerSize);
    int asked = 0;
    if (readAt(self, at, header, headerSize)) {
        uint64_t optionsAt = SPLASH_HEADER + (uint64_t)u32(header + 20) * SPLASH_IMAGE;
        if (optionsAt + 2 <= headerSize) {
            uint64_t offAt = optionsAt + 2 + u16(header + optionsAt);
            if (offAt + 2 <= headerSize && offAt + 2 + u16(header + offAt) <= headerSize) asked = given((const char *)header + offAt + 2, u16(header + offAt));
        }
    }
    HeapFree(GetProcessHeap(), 0, header);
    return asked;
}

/**
 * Starts the splash the block of [size] bytes at [at] in [self] describes, on a thread of its own, unless this run is
 * given one of the options with which the app shows no card; [times], the file the app's card keeps the first step's
 * share of the bar and its time in. Whether it is starting: its [ready] is set once it shows or cannot.
 */
static int startSplash(Splash *s, HANDLE self, uint64_t at, uint32_t size, const wchar_t *times) {
    if (size < SPLASH_HEADER) return 0;
    // A new version tried out by the one that runs (toolkit.appshell.update) shows nothing.
    if (GetEnvironmentVariableW(L"TOOLKIT_UPDATE_TRIAL", NULL, 0) > 0) return 0;
    unsigned char head[SPLASH_HEADER];
    if (!readAt(self, at, head, SPLASH_HEADER) || memcmp(head, "MSSPLASH", 8) != 0) return 0;
    uint32_t headerSize = u32(head + 8);
    if (headerSize < SPLASH_HEADER || headerSize > size || headerSize > (1 << 20)) return 0;
    unsigned char *header = (unsigned char *)allocate(headerSize);
    if (!readAt(self, at, header, headerSize)) return 0;
    s->cardWidth = u32(header + 12);
    s->cardHeight = u32(header + 16);
    s->count = u32(header + 20);
    uint64_t optionsAt = SPLASH_HEADER + (uint64_t)s->count * SPLASH_IMAGE;
    if (s->count == 0 || s->cardWidth == 0 || s->cardHeight == 0 || optionsAt + 2 > headerSize) return 0;
    const char *quiet = (const char *)header + optionsAt + 2;
    uint16_t quietLength = u16(header + optionsAt);
    uint64_t offAt = optionsAt + 2 + quietLength;
    if (offAt + 2 > headerSize || offAt + 2 + u16(header + offAt) > headerSize) return 0;
    for (const char *line = quiet, *end = quiet + quietLength; line < end;) {
        const char *stop = memchr(line, '\n', (size_t)(end - line));
        if (stop == NULL) stop = end;
        if (given(line, (int)(stop - line))) return 0;
        line = stop + 1;
    }
    s->offScreen = given((const char *)header + offAt + 2, u16(header + offAt));
    s->header = header;
    s->at = at;
    s->size = size;
    // Its own handle on this program's file, which the main thread closes once it has unpacked the app.
    if (!DuplicateHandle(GetCurrentProcess(), self, GetCurrentProcess(), &s->file, 0, FALSE, DUPLICATE_SAME_ACCESS)) return 0;

    // The first step's share of the bar and its time in the last start, as the app's card kept them.
    HANDLE kept = CreateFileW(times, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (kept != INVALID_HANDLE_VALUE) {
        char text[128] = {0};
        DWORD read = 0;
        if (ReadFile(kept, text, sizeof(text) - 1, &read, NULL)) {
            char *rest = NULL;
            double share = strtod(text, &rest);
            double expected = strtod(rest, NULL);
            if (share > 0 && share <= 1 && expected > 0) {
                s->share = share;
                s->expected = expected;
            }
        }
        CloseHandle(kept);
    }
    s->ready = CreateEventW(NULL, TRUE, FALSE, NULL);
    if (s->ready == NULL) return 0;
    HANDLE thread = CreateThread(NULL, 0, splashThread, s, 0, NULL);
    if (thread == NULL) return 0;
    CloseHandle(thread);
    splashReady = s->ready;
    return 1;
}

/** The command line after the program's own name, as Windows passed it. */
static const wchar_t *arguments(void) {
    const wchar_t *c = GetCommandLineW();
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

// What a run that ended badly leaves, in apps\launches\<name> beside this program: <pid>.txt (how it ended, as Windows
// numbers it) and <pid>.stderr.txt (what it wrote to its standard error, which an app started by a double click has
// no console for), and where the JVM is told to leave its own report (hs_err_pid<pid>.log) and a heap dump where it ran
// out of memory. The record is there from the app's start, so a launcher that is itself ended leaves it; a run that ends well
// leaves nothing. A companion's run leaves none either way: it is a command in its caller's console, where what it says is
// seen, and its exit code is its answer to the caller, who may ask many times a minute. With the file "dumps" in that directory, or
// TOOLKIT_LAUNCHER_DUMPS=1, this program also watches the app as a debugger does and writes a minidump of it (<pid>.dmp)
// where it dies with an exception nothing handled, or by a fast fail (a C runtime's abort, a corrupted heap), which no
// handler in the process sees; it costs the app a pause for each exception it raises, so it is for finding a crash.

/**
 * The home this run was given in place of the person's, as a script or a test gives one (toolkit.files.Product.givenHome):
 * the directory the environment variable <ID>_PREFERENCES_HOME names, for the product [directory]'s launcher's .cfg names
 * in its option -D<id>.apps=$ROOTDIR/.. (toolkit.packaging.SingleFile). Such a run's record goes there, never among the
 * person's own. Written whole into [out]; 0 where none was given.
 */
static int givenHome(const wchar_t *directory, const wchar_t *name, wchar_t *out) {
    wchar_t *path = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(path, PATH_MAX_W, L"%ls\\app\\%ls.cfg", directory, name);
    path[PATH_MAX_W - 1] = 0;
    HANDLE file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    HeapFree(GetProcessHeap(), 0, path);
    if (file == INVALID_HANDLE_VALUE) return 0;
    LARGE_INTEGER size;
    wchar_t variable[128];
    int n = 0;
    if (GetFileSizeEx(file, &size) && size.QuadPart > 0 && size.QuadPart <= (1 << 24)) {
        char *text = (char *)allocate((size_t)size.QuadPart + 1);
        if (readAt(file, 0, text, (DWORD)size.QuadPart)) {
            text[size.QuadPart] = 0;
            char *end = strstr(text, ".apps=$ROOTDIR/..");
            char *id = end;
            while (id != NULL && id > text && ((id[-1] >= 'a' && id[-1] <= 'z') || (id[-1] >= '0' && id[-1] <= '9') || id[-1] == '-')) id--;
            // The option's own "-D" is no lowercase letter: the walk stops at its D.
            if (id != NULL && id < end && end - id < 64) for (; id < end; id++) variable[n++] = *id == '-' ? L'_' : (wchar_t)(*id >= 'a' ? *id - 'a' + 'A' : *id);
        }
        HeapFree(GetProcessHeap(), 0, text);
    }
    CloseHandle(file);
    if (n == 0) return 0;
    wcscpy(variable + n, L"_PREFERENCES_HOME");
    wchar_t *value = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    DWORD length = GetEnvironmentVariableW(variable, value, PATH_MAX_W);
    int given = length > 0 && length < PATH_MAX_W;
    if (given) {
        DWORD whole = GetFullPathNameW(value, PATH_MAX_W, out, NULL);
        given = whole > 0 && whole < PATH_MAX_W - 128;
    }
    HeapFree(GetProcessHeap(), 0, value);
    return given;
}

static const wchar_t *exitName(DWORD code) {
    switch (code) {
        case 0xC0000005: return L"access violation (a native library read or wrote memory it must not)";
        case 0xC00000FD: return L"stack overflow";
        case 0xC0000409: return L"fast fail (a C runtime's abort or a corrupted stack or heap: no handler in the process runs)";
        case 0xC0000374: return L"heap corruption";
        case 0xC0000017: return L"no memory";
        case 0xC000012D: return L"out of commit memory (the page file is too small)";
        case 0xC000013A: return L"ended by Ctrl+C or a closed console";
        case 0xC0000142: return L"a library failed to start";
        case 0x40010004: return L"ended by a debugger";
        case 0xC0000096: return L"privileged instruction";
        case 0xC000001D: return L"illegal instruction";
        case 0xC0000094: return L"integer divide by zero";
        case 0x80000003: return L"breakpoint";
        case 0xE06D7363: return L"an uncaught C++ exception";
        default: return code == 0 ? L"ended well" : L"";
    }
}

typedef BOOL (WINAPI *DumpWriter)(HANDLE, DWORD, HANDLE, DWORD, void *, void *, void *);

/** Writes a minidump of [process] to [file]: every thread as it stands, the memory their stacks reach and the data segments. */
static void writeDump(HANDLE process, DWORD id, const wchar_t *file) {
    HMODULE help = LoadLibraryW(L"dbghelp.dll");
    if (help == NULL) return;
    DumpWriter write = (DumpWriter)(void *)GetProcAddress(help, "MiniDumpWriteDump");
    HANDLE out = CreateFileW(file, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (write != NULL && out != INVALID_HANDLE_VALUE) {
        // MiniDumpWithDataSegs | WithHandleData | WithUnloadedModules | WithIndirectlyReferencedMemory | WithThreadInfo
        write(process, id, out, 0x1 | 0x4 | 0x20 | 0x40 | 0x1000, NULL, NULL, NULL);
    }
    if (out != INVALID_HANDLE_VALUE) CloseHandle(out);
    FreeLibrary(help);
}

/**
 * Waits for the app, started under this program as its debugger, until it ends: an exception nothing handled, or a fast
 * fail, is dumped to [dump] as the process stands, and all others are passed on to the app's own handlers, as they are
 * with no debugger. Returns its exit code.
 */
static DWORD watch(HANDLE process, DWORD id, const wchar_t *dump) {
    DEBUG_EVENT event;
    int dumped = 0;
    for (;;) {
        if (!WaitForDebugEvent(&event, INFINITE)) return 70;
        DWORD continued = DBG_CONTINUE;
        if (event.dwProcessId == id) {
            switch (event.dwDebugEventCode) {
                case EXCEPTION_DEBUG_EVENT: {
                    continued = DBG_EXCEPTION_NOT_HANDLED;
                    DWORD code = event.u.Exception.ExceptionRecord.ExceptionCode;
                    int fatal = code == 0xC0000409 || code == 0xC00000FD || code == 0xC0000374;
                    if (!dumped && (!event.u.Exception.dwFirstChance || fatal)) {
                        dumped = 1;
                        writeDump(process, id, dump);
                    }
                    break;
                }
                case CREATE_PROCESS_DEBUG_EVENT:
                    if (event.u.CreateProcessInfo.hFile != NULL) CloseHandle(event.u.CreateProcessInfo.hFile);
                    break;
                case LOAD_DLL_DEBUG_EVENT:
                    if (event.u.LoadDll.hFile != NULL) CloseHandle(event.u.LoadDll.hFile);
                    break;
                case EXIT_PROCESS_DEBUG_EVENT: {
                    DWORD code = event.u.ExitProcess.dwExitCode;
                    ContinueDebugEvent(event.dwProcessId, event.dwThreadId, DBG_CONTINUE);
                    return code;
                }
                default:
                    break;
            }
        }
        ContinueDebugEvent(event.dwProcessId, event.dwThreadId, continued);
    }
}

/** Writes [text], [n] characters, as the whole of [record]: UTF-8, as the launcher's other records are. */
static void writeText(const wchar_t *record, const wchar_t *text, int n) {
    HANDLE out = CreateFileW(record, GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (out == INVALID_HANDLE_VALUE) return;
    char utf8[8192];
    int bytes = n > 0 ? WideCharToMultiByte(CP_UTF8, 0, text, n, utf8, sizeof(utf8), NULL, NULL) : 0;
    DWORD written;
    if (bytes > 0) WriteFile(out, utf8, (DWORD)bytes, &written, NULL);
    CloseHandle(out);
}

/** Writes that the run [id] started the app as [process] into [record], which stands where this program ends before the app does. */
static void writeRunning(const wchar_t *record, const wchar_t *app, DWORD id, DWORD process) {
    wchar_t text[1024];
    writeText(record, text, _snwprintf(text, 1024,
        L"launcher record\r\n\r\napp: %ls\r\nprocess: %lu\r\napp process: %lu\r\nrunning, or its launcher ended before it did\r\n", app, id, process));
}

/** Writes how the run [id], of the app as [process], ended into [record]: its exit code, how long it ran, and where its other leavings are. */
static void writeRecord(const wchar_t *record, const wchar_t *app, DWORD id, DWORD process, DWORD code, ULONGLONG milliseconds, const wchar_t *records, int watched, int dumped) {
    wchar_t text[2048];
    int n = _snwprintf(text, 2048,
        L"launcher record\r\n\r\napp: %ls\r\nprocess: %lu\r\napp process: %lu\r\nexit code: 0x%08lX (%lu) %ls\r\nran for: %llu ms\r\n"
        L"watched for crashes (minidump on an unhandled exception): %ls\r\nminidump written: %ls\r\n"
        L"beside this file: <process>.stderr.txt (what the app wrote to its standard error), hs_err_pid<process>.log (the JVM's own report),\r\n"
        L"java_pid<process>.hprof (a heap dump where it ran out of memory), <process>.dmp (the minidump), in %ls\r\n",
        app, id, process, code, code, exitName(code), milliseconds, watched ? L"yes" : L"no", dumped ? L"yes" : L"no", plain(records));
    writeText(record, text, n);
}

#include "java.h"
#include "program.h"

/**
 * Runs the app this program carries; or, where this program is a companion, the app of the program it names beside it,
 * from the companion's own launcher, in the console it was started in, with no splash.
 */
static int start(void) {
    // The run of this program that is the app (java.h), which the run below starts: told so by TOOLKIT_SINGLE_JAVA,
    // which names the app directory's launcher and goes at once, so nothing the app starts inherits it.
    {
        wchar_t *java = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
        DWORD n = GetEnvironmentVariableW(L"TOOLKIT_SINGLE_JAVA", java, PATH_MAX_W);
        if (n > 0 && n < PATH_MAX_W) {
            SetEnvironmentVariableW(L"TOOLKIT_SINGLE_JAVA", NULL);
            return runJava(java);
        }
        HeapFree(GetProcessHeap(), 0, java);
    }
    // The run that is a native program (program.h), told so by TOOLKIT_SINGLE_PROGRAM, which names its library.
    {
        wchar_t *library = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
        DWORD n = GetEnvironmentVariableW(L"TOOLKIT_SINGLE_PROGRAM", library, PATH_MAX_W);
        if (n > 0 && n < PATH_MAX_W) {
            SetEnvironmentVariableW(L"TOOLKIT_SINGLE_PROGRAM", NULL);
            return runProgram(library);
        }
        HeapFree(GetProcessHeap(), 0, library);
    }
    // In the screen's own pixels, so the splash is drawn for the screen's scale, as the app's card is, not stretched.
    // (Windows 10 1703 and later; on one before, the splash does not show: it would be drawn at the wrong scale.) The
    // manifest already makes this program per-monitor aware (v2) where Windows reads it, and Windows then refuses to set
    // it again: what counts is that it is.
    DpiAwareness awareness = (DpiAwareness)(void *)user32("SetProcessDpiAwarenessContext");
    ThreadDpiAwareness current = (ThreadDpiAwareness)(void *)user32("GetThreadDpiAwarenessContext");
    SameDpiAwareness same = (SameDpiAwareness)(void *)user32("AreDpiAwarenessContextsEqual");
    int scaled = awareness != NULL && (awareness(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2) ||
        (current != NULL && same != NULL && same(current(), DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2)));
    FILETIME created, ended, kernel, user;
    ULONGLONG launched = GetProcessTimes(GetCurrentProcess(), &created, &ended, &kernel, &user)
        ? ((ULONGLONG)created.dwHighDateTime << 32) | created.dwLowDateTime : now();
    wchar_t *self = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    DWORD selfLength = GetModuleFileNameW(NULL, self, PATH_MAX_W);
    if (selfLength == 0 || selfLength >= PATH_MAX_W) fail(L"The launcher could not find its own file.");
    HANDLE file = CreateFileW(self, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) fail(L"The launcher could not read its own file.");
    LARGE_INTEGER fileSize;
    unsigned char trailer[TRAILER];
    // A companion reads the app from the program it names beside it, and starts its own launcher from the app's directory.
    char *ownLauncher = NULL;
    uint16_t ownLauncherLength = 0;
    {
        unsigned char tail[COMPANION_TRAILER];
        if (GetFileSizeEx(file, &fileSize) && fileSize.QuadPart >= COMPANION_TRAILER &&
            readAt(file, (uint64_t)fileSize.QuadPart - COMPANION_TRAILER, tail, COMPANION_TRAILER) && memcmp(tail, "MSSINGLC", 8) == 0) {
            if (u32(tail + 12) != VERSION) fail(L"This program was made for a newer launcher than this one.");
            uint16_t programLength = u16(tail + 8);
            ownLauncherLength = u16(tail + 10);
            uint64_t names = (uint64_t)programLength + ownLauncherLength;
            if (programLength == 0 || ownLauncherLength == 0 || names + COMPANION_TRAILER > (uint64_t)fileSize.QuadPart) fail(L"This program is damaged: it names no app.");
            char *program = (char *)allocate((size_t)programLength + 1);
            ownLauncher = (char *)allocate((size_t)ownLauncherLength + 1);
            uint64_t at = (uint64_t)fileSize.QuadPart - COMPANION_TRAILER - names;
            if (!readAt(file, at, program, programLength) || !readAt(file, at + programLength, ownLauncher, ownLauncherLength)) fail(L"This program is damaged: it ends early.");
            if (memchr(program, '/', programLength) || memchr(program, '\\', programLength)) fail(L"This program is damaged: its app is not a program beside it.");
            CloseHandle(file);
            // The app's program, in this program's directory.
            wchar_t *slashAt = wcsrchr(self, L'\\');
            if (slashAt == NULL) fail(L"The launcher could not tell which directory it is in.");
            int length = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, program, programLength, slashAt + 1, PATH_MAX_W - (int)(slashAt + 1 - self) - 1);
            if (length <= 0) fail(L"This program is damaged: its app's name is not UTF-8.");
            slashAt[1 + length] = 0;
            file = CreateFileW(self, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
            if (file == INVALID_HANDLE_VALUE) fail(L"The launcher could not read the app's program beside this one.");
        }
    }
    if (!GetFileSizeEx(file, &fileSize) || fileSize.QuadPart < TRAILER) fail(L"This app's file is damaged: it carries no app.");
    if (!readAt(file, (uint64_t)fileSize.QuadPart - TRAILER, trailer, TRAILER) || memcmp(trailer, "MSSINGLE", 8) != 0) fail(L"This app's file is damaged: it carries no app.");
    uint64_t offset = u64(trailer + 8), size = u64(trailer + 16);
    if (u32(trailer + 56) != VERSION) fail(L"This app was packed for a newer launcher than this one.");
    if (size < 2 || offset + size + TRAILER != (uint64_t)fileSize.QuadPart) fail(L"This app's file is damaged: its size is not the size it was made at.");
    uint32_t splashSize = u32(trailer + 60);
    if (splashSize > offset) fail(L"This app's file is damaged: its splash does not fit in it.");
    wchar_t key[33];
    for (int i = 0; i < 32; i++) {
        char c = (char)trailer[24 + i];
        if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) fail(L"This app's file is damaged: its key is not one.");
        key[i] = (wchar_t)c;
    }
    key[32] = 0;

    // The launcher's path in the directory, and the app's name from it: ditto-ide.exe names ditto-ide.
    unsigned char head[2];
    char *launcherUtf8 = (char *)allocate(65536);
    if (!readAt(file, offset, head, 2)) fail(L"This app's file is damaged: it ends early.");
    uint16_t launcherLength = u16(head);
    if (launcherLength == 0 || !readAt(file, offset + 2, launcherUtf8, launcherLength)) fail(L"This app's file is damaged: it names no launcher.");
    wchar_t *name = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    int nameLength = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, launcherUtf8, launcherLength, name, PATH_MAX_W - 1);
    if (nameLength <= 0) fail(L"This app's file is damaged: its launcher's name is not UTF-8.");
    name[nameLength] = 0;
    const wchar_t *slash = wcsrchr(name, L'/');
    if (slash) memmove(name, slash + 1, (wcslen(slash + 1) + 1) * sizeof(wchar_t));
    wchar_t *dot = wcsrchr(name, L'.');
    if (dot) *dot = 0;
    if (name[0] == 0) fail(L"This app's file is damaged: its launcher has no name.");

    // The apps directory beside this program, as a \\?\ path, so no file of the app is too long a path for Windows.
    wchar_t *base = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    if (!extended(self, base)) fail(L"The launcher could not tell which directory it is in.");
    wchar_t *own = wcsrchr(base, L'\\');
    if (own == NULL || wcslen(base) >= PATH_MAX_W - 128) fail(L"The launcher could not tell which directory it is in.");
    wcscpy(own, L"\\apps");
    // Or, for an app kept in the person's home, the one there; where there is no home to write in, still the one beside it.
    wchar_t homeName[256];
    wchar_t *beside = NULL;
    int homed = readHome(file, offset - splashSize, homeName);
    if (homed) {
        // A native program's library, as isProgramLibrary tells one, is given its paths in UTF-8.
        int java = launcherLength < 4 || _strnicmp(launcherUtf8 + launcherLength - 4, ".dll", 4) != 0;
        wchar_t *there = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
        if (homeBase(homeName, java, there)) {
            beside = base;
            base = there;
        } else {
            HeapFree(GetProcessHeap(), 0, there);
        }
        SetLastError(0);
    }

    // The app's card, at once: before anything is unpacked or started.
    Splash splash = {0};
    splash.launched = launched;
    wchar_t *times = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(times, PATH_MAX_W, L"%ls\\%ls.opening", base, name);
    times[PATH_MAX_W - 1] = 0;
    // Off the screen, on a private desktop of its own (desktop.h): the app, and its splash before it.
    wchar_t desktopName[DESKTOP_NAME_ROOM];
    HDESK desktop = NULL;
    // A companion starts in its console; what it starts off the screen, its launcher's program starts there itself.
    if (ownLauncher == NULL && offScreenGiven(file, offset - splashSize, splashSize)) {
        desktop = privateDesktop(desktopName);
        if (desktop == NULL) fail(L"The launcher could not make a private desktop to run this app off the screen on.");
    }
    splash.desktop = desktop;
    int splashing = ownLauncher == NULL && scaled && startSplash(&splash, file, offset - splashSize, splashSize, times);

    wchar_t *directory = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *directoryName = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *launcher = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(directoryName, PATH_MAX_W, L"%ls-%ls", name, key);
    _snwprintf(directory, PATH_MAX_W, L"%ls\\%ls", base, directoryName);
    if (!under(directory, launcherUtf8, launcherLength, launcher)) fail(L"This app's file is damaged: it names a launcher outside its directory.");
    // A companion's own launcher in the app's directory, which is there once the app's is.
    wchar_t *ownPath = NULL;
    if (ownLauncher != NULL) {
        ownPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
        if (!under(directory, ownLauncher, ownLauncherLength, ownPath)) fail(L"This program is damaged: it names a launcher outside the app's directory.");
    }
    {
        wchar_t *each = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
        _snwprintf(each, PATH_MAX_W, L"%ls\\x", base);
        parents(each);
        HeapFree(GetProcessHeap(), 0, each);
    }

    // One run of this app at a time chooses its directory, unpacks it, starts from it and removes other versions: held until
    // the app has started and its directory is marked as running.
    wchar_t *lockPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(lockPath, PATH_MAX_W, L"%ls\\%ls.lock", base, name);
    HANDLE lock = opened(lockPath, GENERIC_READ | GENERIC_WRITE, 2000);
    if (lock == INVALID_HANDLE_VALUE) fail(L"The launcher could not open this app's lock where it unpacks it.");
    OVERLAPPED whole = {0};
    if (!LockFileEx(lock, LOCKFILE_EXCLUSIVE_LOCK, 0, 1, 0, &whole)) fail(L"The launcher could not take this app's lock where it unpacks it.");

    ULONGLONG unpacking = 0, unpacked = 0;
    // The app is unpacked where it runs, with no rename of the finished directory (a scanner or indexer reading its files
    // can fail a rename of thousands of them at the last step, as Windows said "There are no more files" once in 11 smoke
    // runs, 12-17): the file `.unpacked` in it, written after everything else, says it is whole.
    wchar_t *whole_ = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(whole_, PATH_MAX_W, L"%ls\\.unpacked", directory);
    if (GetFileAttributesW(whole_) == INVALID_FILE_ATTRIBUTES) {
        // A run from a directory with a launcher and no mark, made by a launcher before the mark: whole, never removed under it.
        HANDLE held = GetFileAttributesW(launcher) != INVALID_FILE_ATTRIBUTES ? marker(directory, 1) : INVALID_HANDLE_VALUE;
        int running = GetFileAttributesW(launcher) != INVALID_FILE_ATTRIBUTES && held == NULL;
        if (held != NULL && held != INVALID_HANDLE_VALUE) dropMarker(held);
        if (!running) {
            unpacking = now();
            // A directory of this name with no mark is what a stopped unpack or removal left: it goes first.
            removeTree(directory);
            unpack(file, offset, size, key, directory);
            HANDLE mark = CreateFileW(whole_, GENERIC_WRITE, 0, NULL, CREATE_NEW, FILE_ATTRIBUTE_NORMAL, NULL);
            if (mark == INVALID_HANDLE_VALUE) {
                DWORD why = GetLastError();
                removeTree(directory);
                SetLastError(why);
                fail(L"The launcher could not mark this app as unpacked.");
            }
            CloseHandle(mark);
            unpacked = now();
        }
    }
    HeapFree(GetProcessHeap(), 0, whole_);
    CloseHandle(file);
    if (ownPath != NULL && GetFileAttributesW(ownPath) == INVALID_FILE_ATTRIBUTES) fail(L"The app beside this program has no launcher for it.");
    // Marked as running from its directory until the app ends (when this program ends, Windows lets the lock go).
    HANDLE marked = marker(directory, 0);
    if (marked == NULL) fail(L"The launcher could not mark this app as running where it unpacks it.");

    // The app runs with this program's arguments, handles and working directory, and this program waits for it: in a run
    // of this very program (java.h), so its windows are this program's, which the person starts and pins, and the
    // taskbar puts them on that pin. A companion runs its own launcher from the app's directory, as a plain path (Java
    // reads its directory from it), in the console it shares.
    const wchar_t *path = plain(ownPath != NULL ? ownPath : self);
    if (ownPath == NULL && !SetEnvironmentVariableW(isProgramLibrary(launcher) ? L"TOOLKIT_SINGLE_PROGRAM" : L"TOOLKIT_SINGLE_JAVA", plain(launcher))) fail(L"The launcher could not pass this app its launcher's name.");
    const wchar_t *rest = arguments();
    size_t commandLength = wcslen(path) + wcslen(rest) + 4;
    wchar_t *command = (wchar_t *)allocate(commandLength * sizeof(wchar_t));
    _snwprintf(command, commandLength, L"\"%ls\"%ls%ls", path, *rest ? L" " : L"", rest);
    command[commandLength - 1] = 0;
    STARTUPINFOW startup;
    GetStartupInfoW(&startup);
    startup.cb = sizeof(startup);
    startup.lpReserved = NULL;
    startup.lpDesktop = desktop != NULL ? desktopName : NULL;
    // The title passes on as it came, with its flags: started from a shortcut, it names the shortcut (or its app id),
    // which the app's taskbar entry is then known by.
    startup.cbReserved2 = 0;
    startup.lpReserved2 = NULL;
    // The app learns the program people start it by, which outlives this version's directory: what its files' opener
    // and its taskbar entry name.
    if (!SetEnvironmentVariableW(L"TOOLKIT_SINGLE_FILE", self)) fail(L"The launcher could not pass this app its own file's name.");
    // When the person started it (this program's id and start, a FILETIME), which the app's card times its bar from;
    // the splash's window and when it showed, which the card takes the place of; and where the card keeps what the
    // splash's bar needs. A variable an app started this way passes on to what it starts names this program, which
    // the app's card checks, so another app never takes it for its own.
    // With the name of the claim the app makes as it starts, which says the launch and its splash are its own; with
    // none, the app takes neither, and the splash goes at once.
    wchar_t claim[96];
    int claimed = startClaim(claim);
    wchar_t value[256];
    if (claimed) _snwprintf(value, 256, L"%lu %llu %ls", GetCurrentProcessId(), launched, claim);
    else _snwprintf(value, 256, L"%lu %llu", GetCurrentProcessId(), launched);
    value[255] = 0;
    SetEnvironmentVariableW(L"TOOLKIT_LAUNCHED", claimed ? value : NULL);
    if (splashing) WaitForSingleObject(splash.ready, INFINITE);
    if (splashing && !claimed && splash.window != NULL) {
        SendMessageW(splash.window, WM_CLOSE, 0, 0);
        splash.window = NULL;
    }
    if (splashing && splash.window != NULL) {
        _snwprintf(value, 128, L"%llu %llu", (unsigned long long)(uintptr_t)splash.window, splash.shown);
        value[127] = 0;
        SetEnvironmentVariableW(L"TOOLKIT_SPLASH", value);
    } else {
        SetEnvironmentVariableW(L"TOOLKIT_SPLASH", NULL);
    }
    SetEnvironmentVariableW(L"TOOLKIT_SPLASH_TIMES", splashSize > 0 ? plain(times) : NULL);
    // Where this run leaves what it says of how it ended: in the apps directory, under launches\<name>, or there in the
    // home a script or a test gave it, so what it leaves is never taken for the person's. The JVM is told to put its own
    // report and a heap dump there too, whatever options the app's launcher has: a crash that no handler in the process
    // sees still leaves what the JVM knows.
    wchar_t *records = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *home = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(records, PATH_MAX_W, L"%ls\\launches\\%ls", givenHome(directory, name, home) ? home : base, name);
    HeapFree(GetProcessHeap(), 0, home);
    records[PATH_MAX_W - 1] = 0;
    keptDirectories(records);
    DWORD runId = GetCurrentProcessId();
    wchar_t *stderrPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *recordPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *dumpPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    wchar_t *switchPath = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(stderrPath, PATH_MAX_W, L"%ls\\%lu.stderr.txt", records, runId);
    _snwprintf(recordPath, PATH_MAX_W, L"%ls\\%lu.txt", records, runId);
    _snwprintf(dumpPath, PATH_MAX_W, L"%ls\\%lu.dmp", records, runId);
    _snwprintf(switchPath, PATH_MAX_W, L"%ls\\dumps", records);
    stderrPath[PATH_MAX_W - 1] = recordPath[PATH_MAX_W - 1] = dumpPath[PATH_MAX_W - 1] = switchPath[PATH_MAX_W - 1] = 0;
    // The app learns its record, which its crash report takes in; a companion has none.
    if (!SetEnvironmentVariableW(L"TOOLKIT_LAUNCH_RECORD", ownPath == NULL ? plain(recordPath) : NULL) && ownPath == NULL) fail(L"The launcher could not pass this app its record's name.");
    // The directory of the app's temporary files, apps\temp\<name>, which its launcher's options name as java.io.tmpdir
    // (SingleFile): set for the app's own JVM, never through the environment, which every program it starts would inherit.
    wchar_t *temporary = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
    _snwprintf(temporary, PATH_MAX_W, L"%ls\\temp\\%ls", base, name);
    temporary[PATH_MAX_W - 1] = 0;
    keptDirectories(temporary);
    // What the app writes to its standard error, kept where it has no console to show it: not where it was started with handles of its own.
    PROCESS_INFORMATION started;
    // A companion's launcher writes to the console it was started in, which it shares.
    BOOL inherit = ownPath != NULL || (startup.dwFlags & STARTF_USESTDHANDLES) != 0;
    HANDLE errors = INVALID_HANDLE_VALUE;
    if (!inherit) {
        SECURITY_ATTRIBUTES share = {sizeof(share), NULL, TRUE};
        errors = CreateFileW(stderrPath, GENERIC_WRITE, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, &share, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
        if (errors != INVALID_HANDLE_VALUE) {
            startup.dwFlags |= STARTF_USESTDHANDLES;
            startup.hStdInput = NULL;
            startup.hStdOutput = errors;
            startup.hStdError = errors;
            inherit = TRUE;
        }
    }
    // Watched as a debugger watches it where the directory has the file "dumps", or the variable says so.
    wchar_t switched[8];
    int watching = GetFileAttributesW(switchPath) != INVALID_FILE_ATTRIBUTES ||
        (GetEnvironmentVariableW(L"TOOLKIT_LAUNCHER_DUMPS", switched, 8) > 0 && switched[0] == L'1');
    ULONGLONG began = GetTickCount64();
    // Started held, put in a job that ends it with this program (stopping this program stops the app), then let go;
    // never given a console window, which Windows would open for a console program started by this windowless one.
    // A companion's launcher shares its console instead, and Ctrl+C there is the launcher's to answer: this program
    // waits for it to end.
    if (ownPath != NULL) SetConsoleCtrlHandler(NULL, TRUE);
    if (!CreateProcessW(path, command, NULL, NULL, inherit, CREATE_SUSPENDED | (ownPath != NULL ? 0 : CREATE_NO_WINDOW) | (watching ? DEBUG_ONLY_THIS_PROCESS : 0), NULL, NULL, &startup, &started)) fail(L"The launcher could not start this app.");
    if (ownPath == NULL) writeRunning(recordPath, name, runId, started.dwProcessId);
    reportStart(launched, splashing ? splash.shown : 0, unpacking, unpacked);
    if (errors != INVALID_HANDLE_VALUE) CloseHandle(errors);
    HANDLE job = CreateJobObjectW(NULL, NULL);
    if (job != NULL) {
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits = {0};
        // Only the app itself: what it starts in turn is its own, and outlives it where it is meant to.
        limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE | JOB_OBJECT_LIMIT_SILENT_BREAKAWAY_OK;
        if (SetInformationJobObject(job, JobObjectExtendedLimitInformation, &limits, sizeof(limits))) AssignProcessToJobObject(job, started.hProcess);
    }
    // The app's window comes to the front only where this run was allowed to bring one there (it was opened by the
    // person); a run started in the background passes on nothing, and the app takes no focus.
    AllowSetForegroundWindow(started.dwProcessId);
    ResumeThread(started.hThread);
    CloseHandle(started.hThread);
    HeapFree(GetProcessHeap(), 0, command);

    removeOthers(base, name, directoryName);
    // What runs whose launcher was ended with them left, which no end of theirs tidied.
    if (homed) tidyLaunches(base, name, ENDS_KEPT, 0);
    UnlockFileEx(lock, 0, 1, 0, &whole);
    CloseHandle(lock);
    // What a launcher left beside this program before the app was kept in the home; a command asked many times a minute leaves it to the app.
    if (beside != NULL && ownPath == NULL) leaveBeside(beside, base, name);

    DWORD code = 70;
    if (watching) {
        // The app's end is a debug event; it is not to be stopped with this program (it was put in the job already).
        DebugSetProcessKillOnExit(FALSE);
        code = watch(started.hProcess, started.dwProcessId, dumpPath);
    } else {
        WaitForSingleObject(started.hProcess, INFINITE);
        GetExitCodeProcess(started.hProcess, &code);
    }
    ULONGLONG ran = GetTickCount64() - began;
    CloseHandle(started.hProcess);
    if (desktop != NULL) CloseDesktop(desktop);
    // A run that ended badly leaves its record, with what it wrote to its standard error; one that ended well leaves
    // nothing, whatever it said, as on Linux and macOS: records of runs that ended well would only pile up.
    WIN32_FILE_ATTRIBUTE_DATA said;
    int wrote = GetFileAttributesExW(stderrPath, GetFileExInfoStandard, &said) && (said.nFileSizeHigh != 0 || said.nFileSizeLow != 0);
    int dumped = GetFileAttributesW(dumpPath) != INVALID_FILE_ATTRIBUTES;
    int kept = (code != 0 && ownPath == NULL) || dumped;
    if (kept) writeRecord(recordPath, name, runId, started.dwProcessId, code, ran, records, watching, dumped);
    else DeleteFileW(recordPath);
    if (!kept || !wrote) DeleteFileW(stderrPath);
    if (homed) {
        CloseHandle(marked);
        tidyEnd(base, name, lockPath);
    }
    return (int)code;
}

#ifdef TOOLKIT_CONSOLE
int wmain(int argc, wchar_t **argv) {
    (void)argc; (void)argv;
    return start();
}
#else
int WINAPI wWinMain(HINSTANCE instance, HINSTANCE previous, PWSTR line, int show) {
    (void)instance; (void)previous; (void)line; (void)show;
    return start();
}
#endif

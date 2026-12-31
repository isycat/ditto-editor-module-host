// The single-file launcher for Linux: the counterpart of single.c, Windows' (read that file for the format and
// the splash). An app directory (a launcher, its jars and its Java runtime) is carried after this program's own bytes, so
// the app ships as one file (toolkit.packaging.SingleFile writes it). The first run unpacks the directory beside this
// program, into apps/<name>-<key> in its own directory (never the account's data directory), and every
// run starts the launcher there with this program's arguments, standard streams and working directory, and ends with its
// exit code. A directory is unpacked where it runs and checked against its key, and its file `.unpacked` is written last, so a
// run never starts a half-written one. Other versions of the same app are removed once nothing runs from them.
//
// An app written with a home (single.c, "An app kept in the person's home") unpacks into ~/<home>/apps instead, wherever this
// program is, and leaves nothing there but its one version and its last few bad ends.
//
// The carried data is single.c's, at the same version: each file's entry has its permissions (u32, the mode's lower 12
// bits) between its path and its modified time, as Linux needs a program's to run it.
//
// A companion (another of the app's launchers as a program of its own, the editor's command line beside its window) is
// single.c's too: this program followed by the app's program's file name, the companion's launcher's path and the
// "MSSINGLC" trailer, at the same version. Linux has no windowed programs apart from console ones, so it is this same program;
// it starts its launcher with no splash, in its own terminal.
//
// The splash shows on X11 (under XWayland too), through libX11 loaded as it starts, so a machine without it still runs
// the app, without a splash: an override-redirect window in the middle of the screen with the card's pixels, in a
// 32-bit visual where there is one, so its rounded corners blend where a compositor runs. The app's card puts it away
// (toolkit.shell.LauncherSplash) with a client message, TOOLKIT_SPLASH_CLOSE, as Windows' is sent WM_CLOSE.

#define _GNU_SOURCE
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <pthread.h>
#include <pwd.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/file.h>
#include <sys/random.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/stat.h>
#include <sys/prctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include "utf8_posix.h"
#include "zstd/zstd.h"

#define TRAILER 64
#define VERSION 8
#define COMPANION_TRAILER 16
#define CHUNK (1 << 20)
// The bytes of each block a file is carried in (single.c's BLOCK): the last block of a file holds what is left.
#define BLOCK ((uint64_t)8 << 20)

static uint16_t u16(const unsigned char *p) { return (uint16_t)(p[0] | (p[1] << 8)); }

static uint32_t u32(const unsigned char *p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }

static uint64_t u64(const unsigned char *p) { return (uint64_t)u32(p) | ((uint64_t)u32(p + 4) << 32); }

static void closeSplash(void);

/** Says why this app cannot start, on its standard error, and ends with code 70, the splash put away first. */
static void fail(const char *what) {
    int code = errno;
    closeSplash();
    if (code != 0) fprintf(stderr, "%s\n\n%s\n", what, strerror(code));
    else fprintf(stderr, "%s\n", what);
    exit(70);
}

static void *allocate(size_t bytes) {
    void *memory = malloc(bytes);
    if (memory == NULL) fail("The launcher ran out of memory starting this app.");
    return memory;
}

static int readAt(int file, uint64_t at, void *into, size_t size) {
    size_t done = 0;
    while (done < size) {
        ssize_t read = pread(file, (char *)into + done, size - done, (off_t)(at + done));
        if (read <= 0) {
            if (read < 0 && errno == EINTR) continue;
            return 0;
        }
        done += (size_t)read;
    }
    return 1;
}

// ---- SHA-256, as the key names the payload by the first 16 bytes of its digest ----

typedef struct {
    uint32_t state[8];
    uint64_t length;
    unsigned char block[64];
    size_t used;
} Sha256;

static const uint32_t ROUNDS[64] = {
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01,
    0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc,
    0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147,
    0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070, 0x19a4c116, 0x1e376c08,
    0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
    0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
};

#define ROTATE(x, n) (((x) >> (n)) | ((x) << (32 - (n))))

static void shaBlock(Sha256 *sha, const unsigned char *p) {
    uint32_t w[64];
    for (int i = 0; i < 16; i++) w[i] = (uint32_t)p[4 * i] << 24 | (uint32_t)p[4 * i + 1] << 16 | (uint32_t)p[4 * i + 2] << 8 | p[4 * i + 3];
    for (int i = 16; i < 64; i++) {
        uint32_t s0 = ROTATE(w[i - 15], 7) ^ ROTATE(w[i - 15], 18) ^ (w[i - 15] >> 3);
        uint32_t s1 = ROTATE(w[i - 2], 17) ^ ROTATE(w[i - 2], 19) ^ (w[i - 2] >> 10);
        w[i] = w[i - 16] + s0 + w[i - 7] + s1;
    }
    uint32_t a = sha->state[0], b = sha->state[1], c = sha->state[2], d = sha->state[3];
    uint32_t e = sha->state[4], f = sha->state[5], g = sha->state[6], h = sha->state[7];
    for (int i = 0; i < 64; i++) {
        uint32_t t1 = h + (ROTATE(e, 6) ^ ROTATE(e, 11) ^ ROTATE(e, 25)) + ((e & f) ^ (~e & g)) + ROUNDS[i] + w[i];
        uint32_t t2 = (ROTATE(a, 2) ^ ROTATE(a, 13) ^ ROTATE(a, 22)) + ((a & b) ^ (a & c) ^ (b & c));
        h = g, g = f, f = e, e = d + t1, d = c, c = b, b = a, a = t1 + t2;
    }
    sha->state[0] += a, sha->state[1] += b, sha->state[2] += c, sha->state[3] += d;
    sha->state[4] += e, sha->state[5] += f, sha->state[6] += g, sha->state[7] += h;
}

#if defined(__x86_64__)
#include <cpuid.h>
#include <immintrin.h>

/** Whether the processor has the SHA extensions (and the SSSE3 and SSE4.1 they are used with). */
static int shaExtensions(void) {
    unsigned a, b, c, d;
    if (!__get_cpuid(1, &a, &b, &c, &d) || !(c & (1u << 9)) || !(c & (1u << 19))) return 0;
    return __get_cpuid_count(7, 0, &a, &b, &c, &d) && (b & (1u << 29));
}

/**
 * [blocks] blocks of 64 bytes at [p] hashed into [state] with the SHA extensions: the same digest, several times
 * faster than the portable rounds, so a large app unpacks at the speed its disk writes.
 */
__attribute__((target("sha,sse4.1,ssse3")))
static void shaBlocksExtended(uint32_t state[8], const unsigned char *p, size_t blocks) {
    const __m128i swap = _mm_set_epi64x(0x0c0d0e0f08090a0bULL, 0x0405060700010203ULL);
    // The state as the instructions take it: ABEF and CDGH.
    __m128i dcba = _mm_shuffle_epi32(_mm_loadu_si128((const __m128i *)&state[0]), 0xB1);
    __m128i hgfe = _mm_shuffle_epi32(_mm_loadu_si128((const __m128i *)&state[4]), 0x1B);
    __m128i abef = _mm_alignr_epi8(dcba, hgfe, 8);
    __m128i cdgh = _mm_blend_epi16(hgfe, dcba, 0xF0);
    for (; blocks > 0; blocks--, p += 64) {
        __m128i lastAbef = abef, lastCdgh = cdgh;
        __m128i w[4];
        for (int i = 0; i < 4; i++) w[i] = _mm_shuffle_epi8(_mm_loadu_si128((const __m128i *)(p + 16 * i)), swap);
        for (int i = 0; i < 16; i++) {
            __m128i k = _mm_add_epi32(w[i & 3], _mm_loadu_si128((const __m128i *)&ROUNDS[4 * i]));
            cdgh = _mm_sha256rnds2_epu32(cdgh, abef, k);
            abef = _mm_sha256rnds2_epu32(abef, cdgh, _mm_shuffle_epi32(k, 0x0E));
            // The words of the rounds four groups on, from these and the three after.
            if (i < 12) {
                __m128i next = _mm_add_epi32(_mm_sha256msg1_epu32(w[i & 3], w[(i + 1) & 3]), _mm_alignr_epi8(w[(i + 3) & 3], w[(i + 2) & 3], 4));
                w[i & 3] = _mm_sha256msg2_epu32(next, w[(i + 3) & 3]);
            }
        }
        abef = _mm_add_epi32(abef, lastAbef);
        cdgh = _mm_add_epi32(cdgh, lastCdgh);
    }
    __m128i feba = _mm_shuffle_epi32(abef, 0x1B);
    __m128i dchg = _mm_shuffle_epi32(cdgh, 0xB1);
    _mm_storeu_si128((__m128i *)&state[0], _mm_blend_epi16(feba, dchg, 0xF0));
    _mm_storeu_si128((__m128i *)&state[4], _mm_alignr_epi8(dchg, feba, 8));
}
#endif

/** [blocks] blocks of 64 bytes at [p] hashed into [sha]: with the processor's SHA instructions where it has them. */
static void shaBlocks(Sha256 *sha, const unsigned char *p, size_t blocks) {
#if defined(__x86_64__)
    static int extended = -1;
    if (extended < 0) extended = shaExtensions();
    if (extended) {
        shaBlocksExtended(sha->state, p, blocks);
        return;
    }
#endif
    for (; blocks > 0; blocks--, p += 64) shaBlock(sha, p);
}

static void shaStart(Sha256 *sha) {
    static const uint32_t first[8] = {0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};
    memcpy(sha->state, first, sizeof(first));
    sha->length = 0;
    sha->used = 0;
}

static void shaAdd(Sha256 *sha, const void *data, size_t n) {
    const unsigned char *p = (const unsigned char *)data;
    sha->length += n;
    if (sha->used > 0) {
        size_t take = 64 - sha->used < n ? 64 - sha->used : n;
        memcpy(sha->block + sha->used, p, take);
        sha->used += take, p += take, n -= take;
        if (sha->used < 64) return;
        shaBlocks(sha, sha->block, 1);
        sha->used = 0;
    }
    shaBlocks(sha, p, n / 64);
    p += n / 64 * 64, n %= 64;
    memcpy(sha->block, p, n);
    sha->used = n;
}

static void shaEnd(Sha256 *sha, unsigned char digest[32]) {
    uint64_t bits = sha->length * 8;
    unsigned char pad = 0x80, zero = 0, length[8];
    shaAdd(sha, &pad, 1);
    while (sha->used != 56) shaAdd(sha, &zero, 1);
    for (int i = 0; i < 8; i++) length[i] = (unsigned char)(bits >> (56 - 8 * i));
    shaAdd(sha, length, 8);
    for (int i = 0; i < 8; i++) {
        digest[4 * i] = (unsigned char)(sha->state[i] >> 24), digest[4 * i + 1] = (unsigned char)(sha->state[i] >> 16);
        digest[4 * i + 2] = (unsigned char)(sha->state[i] >> 8), digest[4 * i + 3] = (unsigned char)sha->state[i];
    }
}

// ---- Directories ----

/** [utf8] of [n] bytes as a path under [base], into [out] of PATH_MAX; 0 where it would leave [base]. */
static int under(const char *base, const char *utf8, int n, char *out) {
    size_t length = strlen(base);
    if (n <= 0 || length + 2 + (size_t)n >= PATH_MAX || memchr(utf8, 0, (size_t)n) != NULL) return 0;
    memcpy(out, base, length);
    out[length++] = '/';
    memcpy(out + length, utf8, (size_t)n);
    out[length + n] = 0;
    // Nothing outside the directory: no root, no empty name, no "." or "..".
    const char *relative = out + length;
    if (relative[0] == '/') return 0;
    for (const char *c = relative; *c; c++) {
        if (c != relative && c[-1] != '/') continue;
        if (c[0] == '/') return 0;
        if (c[0] == '.' && (c[1] == 0 || c[1] == '/')) return 0;
        if (c[0] == '.' && c[1] == '.' && (c[2] == 0 || c[2] == '/')) return 0;
    }
    return relative[strlen(relative) - 1] != '/';
}

/** Makes every directory above [path]. */
static void parents(char *path) {
    for (char *c = path + 1; *c; c++) {
        if (*c == '/') {
            *c = 0;
            mkdir(path, 0755);
            *c = '/';
        }
    }
}

/**
 * The home this run was given in place of the person's, as a script or a test gives one (toolkit.files.Product.givenHome):
 * the directory the environment variable <ID>_PREFERENCES_HOME names, for the product [directory]'s launcher's .cfg names
 * in its option -D<id>.apps=$ROOTDIR/.. (toolkit.packaging.SingleFile). Such a run's record goes there, never among the
 * person's own. Written whole into [out]; 0 where none was given.
 */
static int givenHome(const char *directory, const char *name, char *out) {
    char *path = (char *)allocate(PATH_MAX);
    snprintf(path, PATH_MAX, "%s/lib/app/%s.cfg", directory, name);
    int file = open(path, O_RDONLY | O_CLOEXEC);
    free(path);
    if (file < 0) return 0;
    struct stat about;
    char variable[128];
    size_t n = 0;
    if (fstat(file, &about) == 0 && about.st_size > 0 && about.st_size <= (1 << 24)) {
        char *text = (char *)allocate((size_t)about.st_size + 1);
        if (readAt(file, 0, text, (size_t)about.st_size)) {
            text[about.st_size] = 0;
            char *end = strstr(text, ".apps=$ROOTDIR/..");
            char *id = end;
            while (id != NULL && id > text && ((id[-1] >= 'a' && id[-1] <= 'z') || (id[-1] >= '0' && id[-1] <= '9') || id[-1] == '-')) id--;
            // The option's own "-D" is no lowercase letter: the walk stops at its D.
            if (id != NULL && id < end && end - id < 64) for (; id < end; id++) variable[n++] = *id == '-' ? '_' : (char)(*id >= 'a' ? *id - 'a' + 'A' : *id);
        }
        free(text);
    }
    close(file);
    if (n == 0) return 0;
    strcpy(variable + n, "_PREFERENCES_HOME");
    const char *value = getenv(variable);
    if (value == NULL || value[0] == 0) return 0;
    char here[PATH_MAX];
    int length = value[0] == '/' ? snprintf(out, PATH_MAX, "%s", value)
        : getcwd(here, sizeof(here)) != NULL ? snprintf(out, PATH_MAX, "%s/%s", here, value) : 0;
    return length > 0 && length < PATH_MAX - 128;
}

/** Makes the directory [path] and those above it, where they are not there. */
static void directories(char *path) {
    for (char *at = path + 1; ; at++) {
        char here = *at;
        if (here == '/' || here == 0) {
            *at = 0;
            mkdir(path, 0755);
            *at = here;
        }
        if (here == 0) break;
    }
}

/** Deletes [path] and all in it; whether it went. Links are removed, never followed. */
static int removeTree(const char *path) {
    struct stat about;
    if (lstat(path, &about) != 0) return errno == ENOENT;
    if (!S_ISDIR(about.st_mode)) return unlink(path) == 0;
    DIR *directory = opendir(path);
    if (directory != NULL) {
        char *child = (char *)allocate(PATH_MAX);
        struct dirent *entry;
        while ((entry = readdir(directory)) != NULL) {
            if (strcmp(entry->d_name, ".") == 0 || strcmp(entry->d_name, "..") == 0) continue;
            snprintf(child, PATH_MAX, "%s/%s", path, entry->d_name);
            removeTree(child);
        }
        closedir(directory);
        free(child);
    }
    return rmdir(path) == 0;
}

static void damaged(const char *partial, const char *why) {
    removeTree(partial);
    errno = 0;
    fail(why);
}

/** The digest of [size] bytes of a file from [offset], worked out on a thread of its own while the files are written. */
typedef struct {
    int file;
    uint64_t offset, size;
    int read;
    unsigned char digest[32];
} Digest;

static uint64_t now(void);

/** When unpack()'s steps ended, as now() counts, for the start report (reportStart): 0 for one that did not come. */
static struct { uint64_t listed, written, hashed; } steps;

/** What the writers spent, summed over them, as now() counts, for the start report: creating, reading, decompressing,
 * writing (a copy the kernel makes counts as writing) and closing files, and when the largest file was done. */
static struct { uint64_t create, read, decode, write, close, largest; } spent;

/** One writer's share of [spent]: [READ], [DECODE] and [WRITE] as indexes into it. */
enum { READ, DECODE, WRITE };

/** The payload's largest file, by its index in the files listed, whose end the start report gives. */
static long largestEntry = -1;

static void *digestThread(void *argument) {
    Digest *d = (Digest *)argument;
    Sha256 sha;
    shaStart(&sha);
    unsigned char *buffer = (unsigned char *)allocate(CHUNK);
    d->read = 1;
    for (uint64_t at = d->offset, end = d->offset + d->size; at < end;) {
        size_t part = end - at < CHUNK ? (size_t)(end - at) : CHUNK;
        if (!readAt(d->file, at, buffer, part)) {
            d->read = 0;
            break;
        }
        shaAdd(&sha, buffer, part);
        at += part;
    }
    shaEnd(&sha, d->digest);
    steps.hashed = now();
    free(buffer);
    return NULL;
}

/** [size] bytes of [from] written to [out] at [offset]: 1, or 0 where it cannot be written. */
static int writeAt(int out, uint64_t offset, const unsigned char *from, size_t size) {
    for (size_t written = 0; written < size;) {
        ssize_t wrote = pwrite(out, from + written, size - written, (off_t)(offset + written));
        if (wrote < 0 && errno == EINTR) continue;
        if (wrote <= 0) return 0;
        written += (size_t)wrote;
    }
    return 1;
}

/**
 * [length] bytes of [self] from [at] written to [out] at [offset]: by the kernel where it can copy between the two files
 * (no copy through this program, a shared extent where the file system makes one) and [*kernel] says it still may, else
 * read and written through [buffer]. 0 where [self] ends early, -1 where [out] cannot be written.
 */
static int copyOut(int self, uint64_t at, int out, uint64_t offset, uint64_t length, unsigned char *buffer, int *kernel, uint64_t *took) {
    while (length > 0 && *kernel) {
        off_t from = (off_t)at, to = (off_t)offset;
        uint64_t t = now();
        ssize_t copied = copy_file_range(self, &from, out, &to, length < CHUNK ? (size_t)length : CHUNK, 0);
        took[WRITE] += now() - t;
        if (copied > 0) {
            at += (uint64_t)copied, offset += (uint64_t)copied, length -= (uint64_t)copied;
            continue;
        }
        if (copied < 0 && errno == EINTR) continue;
        if (copied == 0) return 0;
        // Copies between these two files the kernel does not make (another system's file system, an older kernel):
        // through the buffer from here on.
        if (errno == EXDEV || errno == ENOSYS || errno == EINVAL || errno == EOPNOTSUPP || errno == EBADF) *kernel = 0;
        else return -1;
    }
    while (length > 0) {
        size_t part = length < CHUNK ? (size_t)length : CHUNK;
        uint64_t t = now();
        if (!readAt(self, at, buffer, part)) return 0;
        took[READ] += now() - t;
        t = now();
        if (!writeAt(out, offset, buffer, part)) return -1;
        took[WRITE] += now() - t;
        at += part, offset += part, length -= part;
    }
    return 1;
}

/**
 * A file of the payload to write: where it goes, its permissions and time, and, where it is carried in more than one
 * block, the file this program made for it ([out]) and how many of its blocks are [left] to write.
 */
typedef struct {
    char *path;
    mode_t mode;
    int64_t nanos;
    int out;
    long left;
} Entry;

/**
 * A block of a file to write: its [length] bytes at [offset] in the file, carried in [stored] bytes at [at] in this
 * program's file, a zstd frame of them where fewer. A file of one block, or none, is one piece written whole.
 */
typedef struct {
    long entry;
    uint64_t at, stored, offset, length;
} Piece;

/** The files' blocks, written by threads side by side, each taking the next block not yet taken. */
typedef struct {
    int self;
    Entry *entries;
    Piece *pieces;
    long count;
    long next;
    // The first failure: 1, the file ends early; 2, a file could not be written (with its [error]).
    int failed;
    int error;
} Writers;

/** Largest first, so no thread is left writing a large file alone at the end; a file's blocks in their order. */
static int byLength(const void *a, const void *b) {
    const Piece *x = (const Piece *)a, *y = (const Piece *)b;
    if (x->length != y->length) return x->length < y->length ? 1 : -1;
    if (x->entry != y->entry) return x->entry < y->entry ? -1 : 1;
    return x->offset < y->offset ? -1 : x->offset > y->offset;
}

static void failing(Writers *w, int why, int error) {
    int none = 0;
    if (__atomic_compare_exchange_n(&w->failed, &none, why, 0, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST)) w->error = error;
}

/**
 * The zstd frame of [stored] bytes of [self] from [at], decompressed into [out] at [offset] a chunk at a time through
 * [buffer] and [made] (each CHUNK): 1 where it made the block's [length] bytes and ended there, 0 where the file is
 * damaged (it ends early, the frame is not one, or it makes more or fewer bytes), -1 where [out] cannot be written.
 */
static int unzstd(int self, uint64_t at, uint64_t stored, int out, uint64_t offset, uint64_t length, ZSTD_DCtx *zstd, unsigned char *buffer, unsigned char *made, uint64_t *took) {
    ZSTD_DCtx_reset(zstd, ZSTD_reset_session_only);
    uint64_t total = 0;
    size_t last = 1;
    while (stored > 0) {
        size_t part = stored < CHUNK ? (size_t)stored : CHUNK;
        uint64_t t = now();
        if (!readAt(self, at, buffer, part)) return 0;
        took[READ] += now() - t;
        at += part, stored -= part;
        ZSTD_inBuffer in = {buffer, part, 0};
        ZSTD_outBuffer to;
        do {
            to = (ZSTD_outBuffer){made, CHUNK, 0};
            uint64_t t = now();
            last = ZSTD_decompressStream(zstd, &to, &in);
            took[DECODE] += now() - t;
            if (ZSTD_isError(last) || total + to.pos > length) return 0;
            t = now();
            if (!writeAt(out, offset + total, made, to.pos)) return -1;
            took[WRITE] += now() - t;
            total += to.pos;
        } while (in.pos < in.size || (last != 0 && to.pos == to.size));
    }
    return last == 0 && total == length;
}

static void *writeThread(void *argument) {
    Writers *w = (Writers *)argument;
    unsigned char *buffer = (unsigned char *)malloc(2 * CHUNK);
    unsigned char *made = buffer == NULL ? NULL : buffer + CHUNK;
    ZSTD_DCtx *zstd = ZSTD_createDCtx();
    int kernel = 1;
    uint64_t create = 0, shut = 0, took[3] = {0, 0, 0};
    if (buffer == NULL || zstd == NULL) failing(w, 2, ENOMEM);
    for (long i; __atomic_load_n(&w->failed, __ATOMIC_SEQ_CST) == 0 && (i = __atomic_fetch_add(&w->next, 1, __ATOMIC_SEQ_CST)) < w->count;) {
        Piece *p = &w->pieces[i];
        Entry *e = &w->entries[p->entry];
        // A file of more blocks than one was made as the payload was listed, and its last block written finishes it.
        int whole = e->out < 0;
        uint64_t t = now();
        int out = whole ? open(e->path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600) : e->out;
        create += now() - t;
        if (out < 0) {
            failing(w, 2, errno);
            break;
        }
        int copied = p->stored == p->length ? copyOut(w->self, p->at, out, p->offset, p->length, buffer, &kernel, took)
            : unzstd(w->self, p->at, p->stored, out, p->offset, p->length, zstd, buffer, made, took);
        t = now();
        if (copied == 0) failing(w, 1, 0);
        else if (copied < 0) failing(w, 2, errno);
        else if (whole || __atomic_sub_fetch(&e->left, 1, __ATOMIC_SEQ_CST) == 0) {
            // Its own permissions, a program's to run among them, but never another's to write it.
            fchmod(out, e->mode & 0755);
            // The file's own modified time, which the class archive made against it checks.
            struct timespec times[2] = {{0, UTIME_OMIT}, {(time_t)(e->nanos / 1000000000LL), (long)(e->nanos % 1000000000LL)}};
            if (futimens(out, times) != 0) failing(w, 2, errno);
            if (!whole) e->out = -1;
            close(out);
            uint64_t done = now();
            shut += done - t;
            if (p->entry == largestEntry) spent.largest = done;
            continue;
        }
        if (whole) close(out);
    }
    __atomic_add_fetch(&spent.create, create, __ATOMIC_SEQ_CST);
    __atomic_add_fetch(&spent.read, took[READ], __ATOMIC_SEQ_CST);
    __atomic_add_fetch(&spent.decode, took[DECODE], __ATOMIC_SEQ_CST);
    __atomic_add_fetch(&spent.write, took[WRITE], __ATOMIC_SEQ_CST);
    __atomic_add_fetch(&spent.close, shut, __ATOMIC_SEQ_CST);
    ZSTD_freeDCtx(zstd);
    free(buffer);
    return NULL;
}

/** Closes the files of more blocks than one that a failure left open, before what was unpacked is removed. */
static void closeAll(Entry *entries, long count) {
    for (long i = 0; i < count; i++) {
        if (entries[i].out >= 0) close(entries[i].out);
        entries[i].out = -1;
    }
}

/**
 * Unpacks the payload of [self] at [offset] of [size] into the new directory [into], and checks its bytes against [key],
 * the first 16 bytes of their SHA-256 digest: a file that was cut short or changed on its way is refused, and nothing
 * of it is left behind. The files are written side by side, largest first, by a thread for each processor up to 8, as
 * each file waits on the disk on its own. Each file is carried in blocks of BLOCK bytes, each a zstd frame where that was
 * smaller as the payload was written, decompressed as it is written; the blocks of a large file are written side by side
 * too, so no one file keeps a thread writing alone at the end (a 178 MB class cache did, half the unpack's time). The
 * digest is worked out on a thread of its own as the files are written, over the same bytes as they are carried.
 */
static void unpack(int self, uint64_t offset, uint64_t size, const char *key, const char *into) {
    if (mkdir(into, 0755) != 0) fail("The launcher could not make the directory it unpacks this app into.");
    Digest digest = {self, offset, size, 0, {0}};
    pthread_t hashing;
    int threaded = pthread_create(&hashing, NULL, digestThread, &digest) == 0;
    char *name = (char *)allocate(65536);
    char *path = (char *)allocate(PATH_MAX);
    long room = 1024, count = 0, pieceRoom = 1024, pieces = 0;
    uint64_t largest = 0;
    Entry *entries = (Entry *)allocate(room * sizeof(Entry));
    Piece *piece = (Piece *)allocate(pieceRoom * sizeof(Piece));
    uint64_t *stored = (uint64_t *)allocate(64 * sizeof(uint64_t));
    long storedRoom = 64;
    uint64_t at = offset, end = offset + size;
    unsigned char head[22];
    if (!readAt(self, at, head, 2) || !readAt(self, at + 2, name, u16(head))) damaged(into, "This app's file is damaged: it ends early.");
    at += 2 + u16(head);
    // The files and their directories, in the payload's order: the directories made here, before any file is written,
    // and a file of more blocks than one made too, its length set, for its blocks' writers to write into.
    while (at < end) {
        if (end - at < 22 || !readAt(self, at, head, 2)) damaged(into, "This app's file is damaged: it ends early.");
        uint16_t n = u16(head);
        if (n > end - at - 22 || !readAt(self, at + 2, name, n) || !readAt(self, at + 2 + n, head + 2, 20)) damaged(into, "This app's file is damaged: it ends early.");
        uint64_t length = u64(head + 14);
        at += 2 + n + 20;
        uint64_t blocks = length / BLOCK + (length % BLOCK != 0);
        if (blocks > (end - at) / 8) damaged(into, "This app's file is damaged: a file in it runs past its end.");
        if ((long)blocks > storedRoom) {
            storedRoom = (long)blocks;
            uint64_t *more = (uint64_t *)realloc(stored, (size_t)storedRoom * sizeof(uint64_t));
            if (more == NULL) damaged(into, "The launcher ran out of memory unpacking this app.");
            stored = more;
        }
        unsigned char *sizes = (unsigned char *)stored;
        if (blocks > 0 && !readAt(self, at, sizes, (size_t)blocks * 8)) damaged(into, "This app's file is damaged: it ends early.");
        for (uint64_t b = blocks; b-- > 0;) stored[b] = u64(sizes + 8 * b);
        at += blocks * 8;
        if (!under(into, name, n, path)) damaged(into, "This app's file is damaged: it names a file outside its directory.");
        parents(path);
        if (count == room) {
            room *= 2;
            Entry *more = (Entry *)realloc(entries, (size_t)room * sizeof(Entry));
            if (more == NULL) damaged(into, "The launcher ran out of memory unpacking this app.");
            entries = more;
        }
        Entry *e = &entries[count];
        e->path = strdup(path);
        if (e->path == NULL) damaged(into, "The launcher ran out of memory unpacking this app.");
        e->mode = (mode_t)(u32(head + 2) & 07777);
        e->nanos = (int64_t)u64(head + 6);
        e->out = -1;
        e->left = (long)blocks;
        if (largestEntry < 0 || length > largest) {
            largestEntry = count;
            largest = length;
        }
        count++;
        if (blocks > 1) {
            e->out = open(e->path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
            if (e->out < 0 || ftruncate(e->out, (off_t)length) != 0) {
                closeAll(entries, count);
                removeTree(into);
                fail("The launcher could not write a file of this app where it unpacks it: is the disk full?");
            }
        }
        // Each block, or the empty file's one piece; a block carried in as many bytes as it has goes as it is.
        for (uint64_t b = 0; b < (blocks == 0 ? 1 : blocks); b++) {
            uint64_t part = blocks == 0 ? 0 : b + 1 < blocks ? BLOCK : length - b * BLOCK;
            uint64_t carried = blocks == 0 ? 0 : stored[b];
            if (carried > end - at || (carried == 0) != (part == 0) || carried > part) {
                closeAll(entries, count);
                damaged(into, "This app's file is damaged: a file in it runs past its end.");
            }
            if (pieces == pieceRoom) {
                pieceRoom *= 2;
                Piece *more = (Piece *)realloc(piece, (size_t)pieceRoom * sizeof(Piece));
                if (more == NULL) damaged(into, "The launcher ran out of memory unpacking this app.");
                piece = more;
            }
            piece[pieces++] = (Piece){count - 1, at, carried, b * BLOCK, part};
            at += carried;
        }
    }
    // Largest first, so no thread is left writing a large file alone at the end.
    qsort(piece, (size_t)pieces, sizeof(Piece), byLength);
    steps.listed = now();
    Writers writers = {self, entries, piece, pieces, 0, 0, 0};
    long processors = sysconf(_SC_NPROCESSORS_ONLN);
    int threads = processors < 1 ? 1 : processors > 8 ? 8 : (int)processors;
    pthread_t started[8];
    int running = 0;
    for (int i = 0; i < threads; i++) {
        if (pthread_create(&started[running], NULL, writeThread, &writers) == 0) running++;
    }
    if (running == 0) writeThread(&writers);
    for (int i = 0; i < running; i++) pthread_join(started[i], NULL);
    steps.written = now();
    if (threaded) pthread_join(hashing, NULL);
    else digestThread(&digest);
    closeAll(entries, count);
    if (writers.failed == 1) damaged(into, "This app's file is damaged: it ends early.");
    if (writers.failed != 0) {
        removeTree(into);
        errno = writers.error;
        fail("The launcher could not write a file of this app where it unpacks it: is the disk full?");
    }
    if (!digest.read) damaged(into, "This app's file is damaged: it ends early.");
    static const char hex[] = "0123456789abcdef";
    for (int i = 0; i < 16; i++) {
        if (key[2 * i] != hex[digest.digest[i] >> 4] || key[2 * i + 1] != hex[digest.digest[i] & 15]) damaged(into, "This app's file is damaged: its contents are not those it was made with.");
    }
    for (long i = 0; i < count; i++) free(entries[i].path);
    free(entries);
    free(piece);
    free(stored);
    free(name);
    free(path);
}

/**
 * Opens [directory]'s run marker, <directory>.running beside it, and locks it: [exclusive] to remove the directory (-1 where a
 * run holds it), else shared, which every run holds until its app ends. The lock goes with the process, however it
 * ends, so a marker is never held by a run that is gone.
 */
static int marker(const char *directory, int exclusive) {
    char *path = (char *)allocate(PATH_MAX);
    snprintf(path, PATH_MAX, "%s.running", directory);
    int file = open(path, O_RDWR | O_CREAT | O_CLOEXEC, 0644);
    free(path);
    if (file < 0) return -1;
    if (flock(file, exclusive ? LOCK_EX | LOCK_NB : LOCK_SH) != 0) {
        close(file);
        return -1;
    }
    return file;
}

/**
 * What follows <name>-<32 hex> in [found], a name in the apps directory: "" for a version's directory, ".running" for its
 * marker; NULL where it is not named so, as another app whose name starts with this one's.
 */
static const char *afterKey(const char *found, const char *name) {
    size_t prefix = strlen(name) + 1;
    if (strlen(found) < prefix + 32 || strncmp(found, name, prefix - 1) != 0 || found[prefix - 1] != '-') return NULL;
    const char *key = found + prefix;
    for (int i = 0; i < 32; i++) {
        if (!((key[i] >= '0' && key[i] <= '9') || (key[i] >= 'a' && key[i] <= 'f'))) return NULL;
    }
    return key[32] == 0 || key[32] == '.' ? key + 32 : NULL;
}

/** Whether [suffix] is of a directory a stopped unpack or removal left: .<process>.partial or .<process>.removing, as the launchers name them. */
static int leftUnfinished(const char *suffix) {
    if (suffix[0] != '.' || suffix[1] < '0' || suffix[1] > '9') return 0;
    const char *end = suffix + 1;
    while (*end >= '0' && *end <= '9') end++;
    return strcmp(end, ".partial") == 0 || strcmp(end, ".removing") == 0;
}

/**
 * Removes [base]/<name>-<key> directories other than [keep]: other versions of this app no run holds (their markers), and
 * directories a stopped unpack or removal left. Each is renamed aside before it is deleted, so a directory is either whole in
 * its place or gone. The caller holds the app's lock, so no run is between choosing a directory and marking it. With no
 * [keep] every version goes, but only one marked as unpacked. A link is never the launcher's: it stays.
 */
static void removeOthers(const char *base, const char *name, const char *keep) {
    DIR *directory = opendir(base);
    if (directory == NULL) return;
    char *path = (char *)allocate(PATH_MAX), *aside = (char *)allocate(PATH_MAX);
    size_t keepLength = keep == NULL ? 0 : strlen(keep);
    struct dirent *entry;
    while ((entry = readdir(directory)) != NULL) {
        const char *found = entry->d_name;
        const char *suffix = afterKey(found, name);
        if (suffix == NULL) continue;
        int own = keep != NULL && strncmp(found, keep, keepLength) == 0;
        snprintf(path, PATH_MAX, "%s/%s", base, found);
        struct stat about;
        if (lstat(path, &about) != 0) continue;
        int isDirectory = S_ISDIR(about.st_mode);
        if (suffix[0] == '.') {
            if (isDirectory) {
                // What a stopped unpack or removal left: every unpack and removal runs under the app's lock.
                if (leftUnfinished(suffix)) removeTree(path);
            } else if (!own) {
                // Another version's marker whose directory is gone, once no run holds it.
                char *dot = strrchr(path, '.');
                if (dot != NULL && strcmp(dot, ".running") == 0) {
                    *dot = 0;
                    if (access(path, F_OK) != 0) {
                        int held = marker(path, 1);
                        if (held >= 0) {
                            *dot = '.';
                            unlink(path);
                            close(held);
                        }
                    }
                }
            }
            continue;
        }
        if (own || !isDirectory) continue;
        if (keep == NULL) {
            snprintf(aside, PATH_MAX, "%s/.unpacked", path);
            if (lstat(aside, &about) != 0 || !S_ISREG(about.st_mode)) continue;
        }
        int held = marker(path, 1);
        if (held < 0) continue;
        snprintf(aside, PATH_MAX, "%s.%ld.removing", path, (long)getpid());
        if (rename(path, aside) == 0) {
            removeTree(aside);
            snprintf(aside, PATH_MAX, "%s.running", path);
            unlink(aside);
        }
        close(held);
    }
    closedir(directory);
    free(path);
    free(aside);
}

// ---- An app kept in the person's home (single.c) ----

#define HOME_FOOT 10
/** How many of an app's last bad ends keep what they left (their records, crash logs and heap dumps). */
#define ENDS_KEPT 5

/**
 * The directory in the person's home the app's file names, from the block that ends at [end] in [self], into [out] of 256;
 * 0 where it names none.
 */
static int readHome(int self, uint64_t end, char *out) {
    unsigned char foot[HOME_FOOT];
    if (end < HOME_FOOT || !readAt(self, end - HOME_FOOT, foot, HOME_FOOT) || memcmp(foot + 2, "MSSHOMED", 8) != 0) return 0;
    uint16_t n = u16(foot);
    if (n == 0 || n > 255 || end < (uint64_t)HOME_FOOT + n || !readAt(self, end - HOME_FOOT - n, out, n)) fail("This app's file is damaged: it names no directory for the home.");
    out[n] = 0;
    if (strlen(out) != n || strchr(out, '/') != NULL || strcmp(out, ".") == 0 || strcmp(out, "..") == 0) fail("This app's file is damaged: it names a directory outside the home.");
    return 1;
}

/** Whether [path] is a directory itself, not a link to one. */
static int isDirectory(const char *path) {
    struct stat about;
    return lstat(path, &about) == 0 && S_ISDIR(about.st_mode);
}

/** The apps directory in [name] in the person's home, made where it is not there, into [out]; 0 where there is no home to write in. */
static int homeBase(const char *name, char *out) {
    const char *home = getenv("HOME");
    if (home == NULL || home[0] != '/') {
        struct passwd *person = getpwuid(getuid());
        home = person == NULL ? NULL : person->pw_dir;
    }
    struct stat about;
    if (home == NULL || home[0] != '/' || strlen(home) + strlen(name) >= PATH_MAX - 512) return 0;
    if (stat(home, &about) != 0 || !S_ISDIR(about.st_mode)) return 0;
    snprintf(out, PATH_MAX, "%s/%s/apps", home, name);
    directories(out);
    return stat(out, &about) == 0 && S_ISDIR(about.st_mode) && access(out, W_OK | X_OK) == 0;
}

/** Makes [path] and those above it, again where another app's end removed an empty one meanwhile. */
static void keptDirectories(char *path) {
    for (int i = 0; i < 50; i++) {
        directories(path);
        if (access(path, F_OK) == 0) return;
        usleep(2000);
    }
}

/** Removes the directory [path] where it is empty, and no link. */
static void removeEmpty(const char *path) {
    if (isDirectory(path)) rmdir(path);
}

/**
 * Takes the app's lock, [path]: once it is free where [wait], else -1 where another run holds it. The lock's file goes as an
 * app ends, so one taken is only the lock where it is still the file of that name.
 */
static int takeLock(const char *path, int create, int wait) {
    for (;;) {
        int lock = open(path, O_RDWR | O_CLOEXEC | (create ? O_CREAT : O_NOFOLLOW), 0644);
        if (lock < 0) return -1;
        if (flock(lock, wait ? LOCK_EX : LOCK_EX | LOCK_NB) != 0) {
            close(lock);
            return -1;
        }
        struct stat taken, named;
        if (fstat(lock, &taken) == 0 && stat(path, &named) == 0 && taken.st_dev == named.st_dev && taken.st_ino == named.st_ino) return lock;
        close(lock);
    }
}

/** Removes the markers of [name]'s versions in [base] no run holds; whether a run holds one. The caller holds the app's lock. */
static int dropMarkers(const char *base, const char *name) {
    DIR *directory = opendir(base);
    if (directory == NULL) return 1;
    int running = 0;
    char *path = (char *)allocate(PATH_MAX);
    struct dirent *entry;
    while ((entry = readdir(directory)) != NULL) {
        const char *suffix = afterKey(entry->d_name, name);
        if (suffix == NULL || strcmp(suffix, ".running") != 0) continue;
        snprintf(path, PATH_MAX, "%s/%s", base, entry->d_name);
        int held = open(path, O_RDWR | O_CLOEXEC | O_NOFOLLOW);
        // One that cannot be opened may be a run's.
        if (held < 0 || flock(held, LOCK_EX | LOCK_NB) != 0) running = 1;
        else unlink(path);
        if (held >= 0) close(held);
    }
    closedir(directory);
    free(path);
    return running;
}

/** A file a run left in launches/<name>: of the run [end], and when it was written. */
typedef struct {
    char *file;
    long pid, app, end;
    int ofApp, running;
    int64_t written;
} Left;

/** Whether the process [pid] runs. */
static int runs(long pid) { return pid > 0 && pid <= INT_MAX && (kill((pid_t)pid, 0) == 0 || errno == EPERM); }

/** The process [file] is named after, as the launcher (its record) or the JVM ([ofApp]: its crash log, its heap dump) names what a run leaves; 0 for any other file. */
static long leftBy(const char *file, int *ofApp) {
    static const char *const before[] = {"", "", "", "hs_err_pid", "java_pid"};
    static const char *const after[] = {".txt", ".stderr.txt", ".dmp", ".log", ".hprof"};
    for (int i = 0; i < 5; i++) {
        size_t skip = strlen(before[i]);
        if (strncmp(file, before[i], skip) != 0 || file[skip] < '1' || file[skip] > '9') continue;
        char *end;
        errno = 0;
        long pid = strtol(file + skip, &end, 10);
        if (errno != 0 || strcmp(end, after[i]) != 0) continue;
        *ofApp = i >= 3;
        return pid;
    }
    return 0;
}

/** Whether the file [path] is a launcher's record, and the app's process it names into [app]. */
static int isRecord(const char *path, long *app) {
    char text[1025];
    int file = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (file < 0) return 0;
    ssize_t n = read(file, text, sizeof(text) - 1);
    close(file);
    text[n > 0 ? n : 0] = 0;
    if (strncmp(text, "app ", 4) != 0) return 0;
    const char *named = strstr(text, "\napp process: ");
    *app = named == NULL ? 0 : strtol(named + 14, NULL, 10);
    return 1;
}

/**
 * Of what runs of the app that ended badly left in [records], keeps the last [kept] ends' and removes the others': only the
 * files the launcher and the JVM name so, and none of a run that still runs, but for [ended], this one, once it has ended.
 */
static void tidyRecords(const char *records, int kept, long ended) {
    DIR *directory = isDirectory(records) ? opendir(records) : NULL;
    if (directory == NULL) return;
    Left *left = NULL;
    size_t count = 0, room = 0;
    char *path = (char *)allocate(PATH_MAX);
    struct dirent *entry;
    while ((entry = readdir(directory)) != NULL) {
        int ofApp = 0;
        long pid = leftBy(entry->d_name, &ofApp), app = 0;
        if (pid == 0) continue;
        snprintf(path, PATH_MAX, "%s/%s", records, entry->d_name);
        struct stat about;
        if (lstat(path, &about) != 0 || !S_ISREG(about.st_mode)) continue;
        const char *dot = strchr(entry->d_name, '.');
        if (strcmp(dot, ".txt") == 0 && !isRecord(path, &app)) continue;
        if (count == room) {
            room = room == 0 ? 64 : room * 2;
            Left *more = (Left *)realloc(left, room * sizeof(Left));
            if (more == NULL) break;
            left = more;
        }
        Left *l = &left[count++];
        *l = (Left){strdup(entry->d_name), pid, app, pid, ofApp, pid != ended && runs(pid), (int64_t)about.st_mtim.tv_sec * 1000000000 + about.st_mtim.tv_nsec};
        if (l->file == NULL) fail("The launcher ran out of memory starting this app.");
    }
    closedir(directory);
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
        snprintf(path, PATH_MAX, "%s/%s", records, left[i].file);
        unlink(path);
    }
    for (size_t i = 0; i < count; i++) free(left[i].file);
    free(left);
    free(path);
}

/** Removes [base]'s launches/<name> and temp/<name> where they are empty, and the directories they are in. */
static void removeEmptied(const char *base, const char *name) {
    char *path = (char *)allocate(PATH_MAX);
    static const char *const in[] = {"launches", "temp"};
    for (int i = 0; i < 2; i++) {
        snprintf(path, PATH_MAX, "%s/%s", base, in[i]);
        if (!isDirectory(path)) continue;
        snprintf(path, PATH_MAX, "%s/%s/%s", base, in[i], name);
        removeEmpty(path);
        snprintf(path, PATH_MAX, "%s/%s", base, in[i]);
        removeEmpty(path);
    }
    free(path);
}

/** As the app's run ends, leaves [base] with its version and what the last few bad ends left, unless another run is there. */
static void tidyEnd(const char *base, const char *name, const char *lockPath) {
    // Another run that starts or ends holds the lock: one that ends does so for a moment, one that starts tidies as it ends.
    int lock = takeLock(lockPath, 1, 0);
    for (int i = 0; i < 50 && lock < 0; i++) {
        usleep(20000);
        lock = takeLock(lockPath, 1, 0);
    }
    if (lock < 0) return;
    char *records = (char *)allocate(PATH_MAX);
    snprintf(records, PATH_MAX, "%s/launches", base);
    if (isDirectory(records)) {
        snprintf(records, PATH_MAX, "%s/launches/%s", base, name);
        tidyRecords(records, ENDS_KEPT, (long)getpid());
    }
    free(records);
    if (!dropMarkers(base, name)) {
        removeEmptied(base, name);
        unlink(lockPath);
    }
    close(lock);
}

/**
 * Removes what a launcher left in [old], the apps directory beside this program, before the app was kept in the home
 * ([base]): this app's versions marked as unpacked, its lock, its card's times and its runs' records, once no run is
 * there, then the directory where it is empty. What the app itself kept there (its cache, its crash reports, its temporary
 * files) stays.
 */
static void leaveBeside(const char *old, const char *base, const char *name) {
    struct stat was, is;
    if (!isDirectory(old) || stat(old, &was) != 0 || stat(base, &is) != 0 || (was.st_dev == is.st_dev && was.st_ino == is.st_ino)) return;
    char *path = (char *)allocate(PATH_MAX), *lockPath = (char *)allocate(PATH_MAX);
    snprintf(lockPath, PATH_MAX, "%s/%s.lock", old, name);
    // With no lock no launcher of this app was there; with one held, one starts there now, and the next start comes back.
    int lock = takeLock(lockPath, 0, 0);
    if (lock >= 0) {
        removeOthers(old, name, NULL);
        if (!dropMarkers(old, name)) {
            snprintf(path, PATH_MAX, "%s/launches", old);
            if (isDirectory(path)) {
                snprintf(path, PATH_MAX, "%s/launches/%s", old, name);
                tidyRecords(path, 0, 0);
            }
            removeEmptied(old, name);
            static const char *const emptied[] = {"crashes", "cache"};
            for (int i = 0; i < 2; i++) {
                snprintf(path, PATH_MAX, "%s/%s", old, emptied[i]);
                removeEmpty(path);
            }
            snprintf(path, PATH_MAX, "%s/%s.opening", old, name);
            unlink(path);
            // The lock stays with a version that could not go, for the next start.
            int left = 0;
            DIR *directory = opendir(old);
            struct dirent *entry;
            while (directory != NULL && (entry = readdir(directory)) != NULL) left |= afterKey(entry->d_name, name) != NULL;
            if (directory != NULL) closedir(directory);
            if (!left) unlink(lockPath);
            rmdir(old);
        }
        close(lock);
    }
    free(path);
    free(lockPath);
}

// ---- The splash ----

#define SPLASH_HEADER 24
#define SPLASH_IMAGE 44
/** How far through the first step the bar goes by time alone, as the app's card (OpeningCard.TIMED_MOST). */
#define TIMED_MOST 0.9
/** Off every screen, as the app's card runs off the screen (OffScreen.AT). */
#define OFF_SCREEN (-20000)

/** Now, as Windows' FILETIME counts: 100 ns since 1601, which the app's card reads (LauncherSplash). */
static uint64_t now(void) {
    struct timespec at;
    clock_gettime(CLOCK_REALTIME, &at);
    return ((uint64_t)at.tv_sec + 11644473600ULL) * 10000000ULL + (uint64_t)at.tv_nsec / 100;
}

/** [at] in milliseconds after [launched], both as now() counts, or -1 where [at] never came. */
static double after(uint64_t launched, uint64_t at) { return at == 0 ? -1 : (double)((int64_t)(at - launched)) / 10000.0; }

/**
 * Where TOOLKIT_START_REPORT names a file (a measurement of starts asks for it), adds a line to it of when this run's
 * steps came, in milliseconds after the person started it (-1 for one that did not): its splash shown, its directory's
 * unpacking begun and done (and within it its files listed, written and checked, and its largest file done), and the app
 * started; then what the writers spent creating, reading, decompressing, writing and closing files, summed. Nothing otherwise.
 */
static void reportStart(uint64_t launched, uint64_t shown, uint64_t unpacking, uint64_t unpacked) {
    const char *file = getenv("TOOLKIT_START_REPORT");
    if (file == NULL || *file == 0) return;
    FILE *out = fopen(file, "ae");
    if (out == NULL) return;
    fprintf(out,
        "splash %.1f unpack %.1f %.1f listed %.1f written %.1f hashed %.1f largest %.1f start %.1f"
        " writers create %.1f read %.1f decode %.1f write %.1f close %.1f\n",
        after(launched, shown), after(launched, unpacking), after(launched, unpacked),
        after(launched, steps.listed), after(launched, steps.written), after(launched, steps.hashed), after(launched, spent.largest),
        after(launched, now()), spent.create / 10000.0, spent.read / 10000.0, spent.decode / 10000.0, spent.write / 10000.0,
        spent.close / 10000.0);
    fclose(out);
}

// The few Xlib calls the splash makes, loaded as it starts; X's types as Xlib lays them out on 64-bit Linux.
typedef struct {
    void *visual;
    unsigned long visualid;
    int screen, depth, class_;
    unsigned long red_mask, green_mask, blue_mask;
    int colormap_size, bits_per_rgb;
} XVisualInfoLike;

typedef struct {
    unsigned long background_pixmap, background_pixel, border_pixmap, border_pixel;
    int bit_gravity, win_gravity, backing_store;
    unsigned long backing_planes, backing_pixel;
    int save_under;
    long event_mask, do_not_propagate_mask;
    int override_redirect;
    unsigned long colormap, cursor;
} XSetWindowAttributesLike;

typedef struct {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long window, message_type;
    int format;
    long l[5];
} XClientMessageLike;

static struct {
    void *(*openDisplay)(const char *);
    int (*closeDisplay)(void *);
    unsigned long (*defaultRoot)(void *);
    int (*defaultScreen)(void *);
    int (*displayWidth)(void *, int);
    int (*displayHeight)(void *, int);
    int (*matchVisual)(void *, int, int, int, XVisualInfoLike *);
    unsigned long (*createColormap)(void *, unsigned long, void *, int);
    unsigned long (*createWindow)(void *, unsigned long, int, int, unsigned, unsigned, unsigned, int, unsigned, void *, unsigned long, XSetWindowAttributesLike *);
    void *(*createGC)(void *, unsigned long, unsigned long, void *);
    void *(*createImage)(void *, void *, unsigned, int, int, char *, unsigned, unsigned, int, int);
    int (*putImage)(void *, unsigned long, void *, void *, int, int, int, int, unsigned, unsigned);
    int (*mapWindow)(void *, unsigned long);
    int (*destroyWindow)(void *, unsigned long);
    int (*flush)(void *);
    int (*pending)(void *);
    int (*nextEvent)(void *, void *);
    int (*connectionNumber)(void *);
    unsigned long (*internAtom)(void *, const char *, int);
    int (*changeProperty)(void *, unsigned long, unsigned long, unsigned long, int, int, const unsigned char *, int);
    int (*sendEvent)(void *, unsigned long, int, long, void *);
} x;

typedef struct {
    /** This program's own file, the splash block's place in it, and its header, read. */
    int file;
    uint64_t at;
    uint32_t size, count;
    unsigned char *header;
    uint32_t cardWidth, cardHeight;
    int offScreen;
    /** The first step's share of the bar and how long it took last, in milliseconds (0: not known). */
    double share, expected;
    /** When this program started, as a FILETIME. */
    uint64_t launched;
    // Set by the splash's thread before [ready].
    pthread_mutex_t lock;
    pthread_cond_t changed;
    int ready;
    unsigned long window;
    uint64_t shown;
    // Its picture: with the bar empty, with it full, and as it shows, premultiplied BGRA, [w] by [h].
    uint32_t *emptyPixels, *fullPixels, *pixels;
    int w, h, x, y, fill;
    uint32_t bx, by, bw, bh;
    uint32_t *endPixels, ends;
    void *display, *gc, *image;
    unsigned long closeAtom;
} Splash;

static Splash splash;
static int splashing = 0;

/** As single.c's unrun: [n] pixels from the runs in [data]; 0 where they do not make exactly [n]. */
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

/** As single.c's resized: [from] made [tw] by [th], each pixel the weighed average of what it covers. */
static uint32_t *resized(const uint32_t *from, int fw, int fh, int tw, int th) {
    uint32_t *out = (uint32_t *)allocate((size_t)tw * th * 4);
    double sx = (double)fw / tw, sy = (double)fh / th;
    for (int y = 0; y < th; y++) {
        double top = y * sy, bottom = top + sy;
        for (int x0 = 0; x0 < tw; x0++) {
            double left = x0 * sx, right = left + sx, sum[4] = {0, 0, 0, 0};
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
            out[(size_t)y * tw + x0] = pixel;
        }
    }
    return out;
}

static int scaleTo(int value, int to, int from) { return (int)(((int64_t)value * to + from / 2) / from); }

/** As single.c's readCard: the card [image] describes, [cw] by [ch], read into [s]'s pictures at its size. */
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
    int read = readAt(s->file, s->at + cardAt, packed, cardSize) && unrun(packed, (uint32_t)cardSize, empty, (uint32_t)(cw * ch));
    if (read) {
        memcpy(full, empty, (size_t)cw * ch * 4);
        read = readAt(s->file, s->at + barAt, packed, barSize);
        for (uint64_t y = 0; read && y < bh; y++) {
            memcpy(full + (by + y) * cw + bx, packed + y * bw * 4, bw * 4);
            memcpy(end + y * ends, packed + bw * bh * 4 + y * ends * 4, ends * 4);
        }
    }
    free(packed);
    if (!read) return 0;
    if (cw == s->w && ch == s->h) {
        s->emptyPixels = empty, s->fullPixels = full, s->endPixels = end;
        s->bx = (uint32_t)bx, s->by = (uint32_t)by, s->bw = (uint32_t)bw, s->bh = (uint32_t)bh, s->ends = (uint32_t)ends;
    } else {
        s->emptyPixels = resized(empty, cw, ch, s->w, s->h);
        s->fullPixels = resized(full, cw, ch, s->w, s->h);
        s->bx = (uint32_t)scaleTo((int)bx, s->w, cw);
        s->by = (uint32_t)scaleTo((int)by, s->h, ch);
        s->bw = (uint32_t)scaleTo((int)bw, s->w, cw);
        s->bh = (uint32_t)scaleTo((int)bh, s->h, ch);
        s->ends = (s->bh + 1) / 2;
        s->endPixels = s->bh == 0 ? NULL : resized(end, (int)ends, (int)bh, (int)s->ends, (int)s->bh);
        free(empty);
        free(full);
        free(end);
    }
    return s->bh > 0 && s->endPixels != NULL;
}

/** The splash's picture with the bar [fill] pixels long, as the app's card draws it (none at 0), put on the screen. */
static void drawBar(Splash *s, int fill) {
    s->fill = fill;
    int w = s->w;
    for (uint32_t y = s->by; y < s->by + s->bh; y++) {
        memcpy(s->pixels + (size_t)y * w + s->bx, s->emptyPixels + (size_t)y * w + s->bx, (size_t)s->bw * 4);
    }
    if (fill > 0) {
        int end = fill - (int)s->ends;
        for (uint32_t y = s->by; y < s->by + s->bh; y++) {
            size_t row = (size_t)y * w + s->bx;
            if (end > 0) memcpy(s->pixels + row, s->fullPixels + row, (size_t)end * 4);
            for (uint32_t c = 0; c < s->ends; c++) {
                if (end + (int)c >= 0) s->pixels[row + end + c] = s->endPixels[(size_t)(y - s->by) * s->ends + c];
            }
        }
    }
    x.putImage(s->display, s->window, s->gc, s->image, 0, 0, 0, 0, (unsigned)s->w, (unsigned)s->h);
    x.flush(s->display);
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

static void splashReady(Splash *s) {
    pthread_mutex_lock(&s->lock);
    s->ready = 1;
    pthread_cond_broadcast(&s->changed);
    pthread_mutex_unlock(&s->lock);
}

static int loadX(void) {
    void *library = dlopen("libX11.so.6", RTLD_NOW | RTLD_LOCAL);
    if (library == NULL) return 0;
#define LOAD(field, name) if ((*(void **)&x.field = dlsym(library, name)) == NULL) return 0
    LOAD(openDisplay, "XOpenDisplay");
    LOAD(closeDisplay, "XCloseDisplay");
    LOAD(defaultRoot, "XDefaultRootWindow");
    LOAD(defaultScreen, "XDefaultScreen");
    LOAD(displayWidth, "XDisplayWidth");
    LOAD(displayHeight, "XDisplayHeight");
    LOAD(matchVisual, "XMatchVisualInfo");
    LOAD(createColormap, "XCreateColormap");
    LOAD(createWindow, "XCreateWindow");
    LOAD(createGC, "XCreateGC");
    LOAD(createImage, "XCreateImage");
    LOAD(putImage, "XPutImage");
    LOAD(mapWindow, "XMapWindow");
    LOAD(destroyWindow, "XDestroyWindow");
    LOAD(flush, "XFlush");
    LOAD(pending, "XPending");
    LOAD(nextEvent, "XNextEvent");
    LOAD(connectionNumber, "XConnectionNumber");
    LOAD(internAtom, "XInternAtom");
    LOAD(changeProperty, "XChangeProperty");
    LOAD(sendEvent, "XSendEvent");
#undef LOAD
    return 1;
}

/** The interface's scale, as Java takes it on Linux: GDK_SCALE where it is set, else 1. */
static int interfaceScale(void) {
    const char *gdk = getenv("GDK_SCALE");
    int scale = gdk != NULL ? atoi(gdk) : 1;
    return scale >= 1 && scale <= 8 ? scale : 1;
}

/**
 * The splash's thread: makes its window, draws the card for the interface's scale, shows it in the middle of the
 * screen (or off every screen) without taking the focus, moves its bar on, and ends once the app's card has taken its
 * place (it is sent TOOLKIT_SPLASH_CLOSE). [ready] is set once it shows, or once it cannot.
 */
static void *splashThread(void *argument) {
    Splash *s = (Splash *)argument;
    void *display = loadX() ? x.openDisplay(NULL) : NULL;
    if (display == NULL) goto gone;
    s->display = display;
    int screen = x.defaultScreen(display);
    unsigned long root = x.defaultRoot(display);
    int scale = interfaceScale();
    s->w = (int)s->cardWidth * scale;
    s->h = (int)s->cardHeight * scale;
    s->x = s->offScreen ? OFF_SCREEN : (x.displayWidth(display, screen) - s->w) / 2;
    s->y = s->offScreen ? OFF_SCREEN : (x.displayHeight(display, screen) - s->h) / 2;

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

    // A 32-bit visual where there is one, so the card's corners blend with what is under it where a compositor runs.
    XVisualInfoLike visual;
    memset(&visual, 0, sizeof(visual));
    int depth = 32;
    if (!x.matchVisual(display, screen, 32, 4 /* TrueColor */, &visual)) {
        if (!x.matchVisual(display, screen, 24, 4, &visual)) goto gone;
        depth = 24;
    }
    XSetWindowAttributesLike attributes;
    memset(&attributes, 0, sizeof(attributes));
    attributes.override_redirect = 1;
    attributes.colormap = x.createColormap(display, root, visual.visual, 0);
    // ExposureMask: drawn again wherever another window uncovers it, as one stacked over it for a moment does.
    attributes.event_mask = 1L << 15;
    // CWBackPixel, CWBorderPixel, CWOverrideRedirect, CWEventMask, CWColormap.
    unsigned long mask = (1L << 1) | (1L << 3) | (1L << 9) | (1L << 11) | (1L << 13);
    s->window = x.createWindow(display, root, s->x, s->y, (unsigned)s->w, (unsigned)s->h, 0, depth, 1 /* InputOutput */, visual.visual, mask, &attributes);
    if (s->window == 0) goto gone;
    // Its process, which the app's card checks before it takes the splash's place.
    long pid = (long)getpid();
    x.changeProperty(display, s->window, x.internAtom(display, "_NET_WM_PID", 0), 6 /* XA_CARDINAL */, 32, 0, (const unsigned char *)&pid, 1);
    unsigned long splashType = x.internAtom(display, "_NET_WM_WINDOW_TYPE_SPLASH", 0);
    x.changeProperty(display, s->window, x.internAtom(display, "_NET_WM_WINDOW_TYPE", 0), 4 /* XA_ATOM */, 32, 0, (const unsigned char *)&splashType, 1);
    s->closeAtom = x.internAtom(display, "TOOLKIT_SPLASH_CLOSE", 0);
    s->gc = x.createGC(display, s->window, 0, NULL);
    s->pixels = (uint32_t *)allocate((size_t)s->w * s->h * 4);
    memcpy(s->pixels, s->emptyPixels, (size_t)s->w * s->h * 4);
    // Without a 32-bit visual the alpha byte goes unread: the card over black, as premultiplied pixels already are.
    // ZPixmap, 32 bits a pixel: Xlib's pixels in the machine's order, B, G, R, A in memory, as the card's are.
    s->image = x.createImage(display, visual.visual, (unsigned)depth, 2, 0, (char *)s->pixels, (unsigned)s->w, (unsigned)s->h, 32, 0);
    if (s->image == NULL) goto gone;
    x.mapWindow(display, s->window);
    drawBar(s, barNow(s));
    s->shown = now();
    splashReady(s);

    int fd = x.connectionNumber(display);
    unsigned char event[192];
    for (;;) {
        while (x.pending(display) > 0) {
            x.nextEvent(display, event);
            XClientMessageLike *message = (XClientMessageLike *)event;
            if (message->type == 33 /* ClientMessage */ && message->message_type == s->closeAtom) goto closed;
            if (message->type == 12 /* Expose */) drawBar(s, s->fill);
        }
        int fill = barNow(s);
        if (fill != s->fill) drawBar(s, fill);
        struct pollfd wait = {fd, POLLIN, 0};
        poll(&wait, 1, 15);
    }
closed:
    x.destroyWindow(display, s->window);
    x.flush(display);
    pthread_mutex_lock(&s->lock);
    s->window = 0;
    pthread_mutex_unlock(&s->lock);
    return NULL;
gone:
    s->window = 0;
    splashReady(s);
    return NULL;
}

/** Puts the splash away, where it shows: as the app could not start. */
static void closeSplash(void) {
    if (!splashing) return;
    pthread_mutex_lock(&splash.lock);
    while (!splash.ready) pthread_cond_wait(&splash.changed, &splash.lock);
    unsigned long window = splash.window;
    pthread_mutex_unlock(&splash.lock);
    if (window == 0) return;
    // Through a connection of its own, as the app's card would.
    void *display = x.openDisplay(NULL);
    if (display == NULL) return;
    XClientMessageLike message;
    memset(&message, 0, sizeof(message));
    message.type = 33;
    message.window = window;
    message.message_type = x.internAtom(display, "TOOLKIT_SPLASH_CLOSE", 0);
    message.format = 32;
    x.sendEvent(display, window, 0, 0, &message);
    x.flush(display);
    x.closeDisplay(display);
}

// The app's claim (toolkit.shell.LauncherSplash), as on Windows (single.c): a socket named for this run alone, in
// the user's runtime directory, which the app's JVM connects to as it starts. The first to connect is the app: what it
// starts in turn inherits the socket's name, but finds it gone. Over it the app says when its card is on the screen
// ("close <the card's window>\n"), and the splash goes; where the connection ends with nothing said (the app ended, or
// handed over to a run of its own), the splash goes too. Nothing else puts the splash away while the app runs.

/** The claim's socket file while no app has connected; removed once one has, or as this program ends. */
static char claimPath[sizeof(((struct sockaddr_un *)0)->sun_path)];

/** Takes the app's one connection on [argument] (its listening socket), reads its line, and puts the splash away. */
static void *claimThread(void *argument) {
    int listening = (int)(intptr_t)argument;
    int app = accept4(listening, NULL, NULL, SOCK_CLOEXEC);
    close(listening);
    unlink(claimPath);
    if (app >= 0) {
        char c;
        // Its one line, or its end: either way the splash goes.
        while (read(app, &c, 1) == 1 && c != '\n') {}
        close(app);
    }
    closeSplash();
    return NULL;
}

/**
 * Makes the app's claim, its socket's path into [claimPath], in [runtime] (the user's runtime directory, else the app's
 * temporary directory), and waits for it on a thread of its own; 0 where it cannot be made, and the app then has no
 * splash to take.
 */
static int startClaim(const char *runtime) {
    unsigned long long tag = 0;
    if (runtime == NULL || getrandom(&tag, sizeof(tag), 0) != (ssize_t)sizeof(tag)) return 0;
    int n = snprintf(claimPath, sizeof(claimPath), "%s/toolkit-splash-%ld-%016llx", runtime, (long)getpid(), tag);
    if (n <= 0 || n >= (int)sizeof(claimPath)) {
        claimPath[0] = 0;
        return 0;
    }
    int listening = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (listening < 0) return 0;
    struct sockaddr_un address;
    memset(&address, 0, sizeof(address));
    address.sun_family = AF_UNIX;
    memcpy(address.sun_path, claimPath, (size_t)n + 1);
    // Only this user's programs may connect (the file's mode, as made under this mask).
    mode_t was = umask(0077);
    int bound = bind(listening, (struct sockaddr *)&address, sizeof(address)) == 0;
    umask(was);
    pthread_t thread;
    if (!bound || listen(listening, 1) != 0 || pthread_create(&thread, NULL, claimThread, (void *)(intptr_t)listening) != 0) {
        close(listening);
        if (bound) unlink(claimPath);
        claimPath[0] = 0;
        return 0;
    }
    pthread_detach(thread);
    return 1;
}

/** Whether [option] (UTF-8, [n] bytes) is one of [argv]'s arguments. */
static int given(int argc, char **argv, const char *option, int n) {
    if (n <= 0) return 0;
    for (int i = 1; i < argc; i++) {
        if ((int)strlen(argv[i]) == n && memcmp(argv[i], option, (size_t)n) == 0) return 1;
    }
    return 0;
}

/**
 * Starts the splash the block of [size] bytes at [at] in [self] describes, on a thread of its own, unless this run is
 * given one of the options with which the app shows no card, or there is no X display; [times], the file the app's
 * card keeps the first step's share of the bar and its time in. Whether it is starting.
 */
static int startSplash(Splash *s, int self, uint64_t at, uint32_t size, const char *times, int argc, char **argv) {
    if (size < SPLASH_HEADER || getenv("DISPLAY") == NULL) return 0;
    // A new version tried out by the one that runs (toolkit.appshell.update) shows nothing.
    if (getenv("TOOLKIT_UPDATE_TRIAL") != NULL) return 0;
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
        if (given(argc, argv, line, (int)(stop - line))) return 0;
        line = stop + 1;
    }
    s->offScreen = given(argc, argv, (const char *)header + offAt + 2, u16(header + offAt));
    s->header = header;
    s->at = at;
    s->size = size;
    s->file = dup(self);
    if (s->file < 0) return 0;
    fcntl(s->file, F_SETFD, FD_CLOEXEC);
    FILE *kept = fopen(times, "re");
    if (kept != NULL) {
        double share = 0, expected = 0;
        if (fscanf(kept, "%lf %lf", &share, &expected) == 2 && share > 0 && share <= 1 && expected > 0) {
            s->share = share;
            s->expected = expected;
        }
        fclose(kept);
    }
    pthread_mutex_init(&s->lock, NULL);
    pthread_cond_init(&s->changed, NULL);
    pthread_t thread;
    if (pthread_create(&thread, NULL, splashThread, s) != 0) return 0;
    pthread_detach(thread);
    return 1;
}

// ---- The run ----

static volatile pid_t child = 0;

/** A signal that would end this program goes to the app, which ends as it would have, and this program with it. */
static void passOn(int signal) {
    if (child > 0) kill(child, signal);
}

int main(int argc, char **argv) {
    uint64_t launched = now();
    char *self = (char *)allocate(PATH_MAX);
    ssize_t selfLength = readlink("/proc/self/exe", self, PATH_MAX - 1);
    if (selfLength <= 0) fail("The launcher could not find its own file.");
    self[selfLength] = 0;
    int file = open(self, O_RDONLY | O_CLOEXEC);
    if (file < 0) fail("The launcher could not read its own file.");
    struct stat about;
    unsigned char trailer[TRAILER];
    // A companion reads the app from the program it names beside it, and starts its own launcher from the app's directory.
    char *ownLauncher = NULL;
    uint16_t ownLauncherLength = 0;
    {
        unsigned char tail[COMPANION_TRAILER];
        if (fstat(file, &about) == 0 && about.st_size >= COMPANION_TRAILER &&
            readAt(file, (uint64_t)about.st_size - COMPANION_TRAILER, tail, COMPANION_TRAILER) && memcmp(tail, "MSSINGLC", 8) == 0) {
            if (u32(tail + 12) != VERSION) fail("This program was made for a newer launcher than this one.");
            uint16_t programLength = u16(tail + 8);
            ownLauncherLength = u16(tail + 10);
            uint64_t names = (uint64_t)programLength + ownLauncherLength;
            if (programLength == 0 || ownLauncherLength == 0 || names + COMPANION_TRAILER > (uint64_t)about.st_size) fail("This program is damaged: it names no app.");
            char *program = (char *)allocate((size_t)programLength + 1);
            ownLauncher = (char *)allocate((size_t)ownLauncherLength + 1);
            uint64_t at = (uint64_t)about.st_size - COMPANION_TRAILER - names;
            if (!readAt(file, at, program, programLength) || !readAt(file, at + programLength, ownLauncher, ownLauncherLength)) fail("This program is damaged: it ends early.");
            program[programLength] = 0;
            ownLauncher[ownLauncherLength] = 0;
            if (strchr(program, '/') || strlen(program) != programLength || program[0] == '.') fail("This program is damaged: its app is not a program beside it.");
            close(file);
            // The app's program, in this program's directory.
            char *slashAt = strrchr(self, '/');
            if (slashAt == NULL || (size_t)(slashAt + 1 - self) + programLength >= PATH_MAX) fail("The launcher could not tell which directory it is in.");
            strcpy(slashAt + 1, program);
            file = open(self, O_RDONLY | O_CLOEXEC);
            if (file < 0) fail("The launcher could not read the app's program beside this one.");
        }
    }
    errno = 0;
    if (fstat(file, &about) != 0 || about.st_size < TRAILER) fail("This app's file is damaged: it carries no app.");
    uint64_t fileSize = (uint64_t)about.st_size;
    if (!readAt(file, fileSize - TRAILER, trailer, TRAILER) || memcmp(trailer, "MSSINGLE", 8) != 0) fail("This app's file is damaged: it carries no app.");
    uint64_t offset = u64(trailer + 8), size = u64(trailer + 16);
    if (u32(trailer + 56) != VERSION) fail("This app was packed for a newer launcher than this one.");
    if (size < 2 || offset + size + TRAILER != fileSize) fail("This app's file is damaged: its size is not the size it was made at.");
    uint32_t splashSize = u32(trailer + 60);
    if (splashSize > offset) fail("This app's file is damaged: its splash does not fit in it.");
    char key[33];
    for (int i = 0; i < 32; i++) {
        char c = (char)trailer[24 + i];
        if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) fail("This app's file is damaged: its key is not one.");
        key[i] = c;
    }
    key[32] = 0;

    // The launcher's path in the directory, and the app's name from it: bin/ditto-ide names ditto-ide.
    unsigned char head[2];
    char *launcherUtf8 = (char *)allocate(65536);
    if (!readAt(file, offset, head, 2)) fail("This app's file is damaged: it ends early.");
    uint16_t launcherLength = u16(head);
    if (launcherLength == 0 || !readAt(file, offset + 2, launcherUtf8, launcherLength)) fail("This app's file is damaged: it names no launcher.");
    char *name = (char *)allocate((size_t)launcherLength + 1);
    memcpy(name, launcherUtf8, launcherLength);
    name[launcherLength] = 0;
    char *slash = strrchr(name, '/');
    if (slash) memmove(name, slash + 1, strlen(slash + 1) + 1);
    if (name[0] == 0 || name[0] == '.') fail("This app's file is damaged: its launcher has no name.");

    // The apps directory beside this program.
    char *base = (char *)allocate(PATH_MAX);
    snprintf(base, PATH_MAX, "%s", self);
    char *own = strrchr(base, '/');
    if (own == NULL || strlen(base) >= PATH_MAX - 256) fail("The launcher could not tell which directory it is in.");
    strcpy(own, "/apps");
    // Or, for an app kept in the person's home, the one there; where there is no home to write in, still the one beside it.
    char homeName[256];
    char *beside = NULL;
    int kept = readHome(file, offset - splashSize, homeName);
    if (kept) {
        char *there = (char *)allocate(PATH_MAX);
        if (homeBase(homeName, there)) {
            beside = base;
            base = there;
        } else {
            free(there);
        }
        errno = 0;
    }

    // The app's card, at once: before anything is unpacked or started.
    splash.launched = launched;
    char *times = (char *)allocate(PATH_MAX);
    snprintf(times, PATH_MAX, "%s/%s.opening", base, name);
    splashing = ownLauncher != NULL ? 0 : startSplash(&splash, file, offset - splashSize, splashSize, times, argc, argv);

    char *directory = (char *)allocate(PATH_MAX), *directoryName = (char *)allocate(PATH_MAX), *launcher = (char *)allocate(PATH_MAX);
    snprintf(directoryName, PATH_MAX, "%s-%s", name, key);
    snprintf(directory, PATH_MAX, "%s/%s", base, directoryName);
    if (!under(directory, launcherUtf8, launcherLength, launcher)) fail("This app's file is damaged: it names a launcher outside its directory.");
    // A companion's own launcher in the app's directory, which is there once the app's is.
    char *ownPath = NULL;
    if (ownLauncher != NULL) {
        ownPath = (char *)allocate(PATH_MAX);
        if (!under(directory, ownLauncher, ownLauncherLength, ownPath)) fail("This program is damaged: it names a launcher outside the app's directory.");
    }
    {
        char *each = (char *)allocate(PATH_MAX);
        snprintf(each, PATH_MAX, "%s/x", base);
        parents(each);
        free(each);
    }

    // One run of this app at a time chooses its directory, unpacks it, starts from it and removes other versions.
    char *lockPath = (char *)allocate(PATH_MAX);
    snprintf(lockPath, PATH_MAX, "%s/%s.lock", base, name);
    int lock = takeLock(lockPath, 1, 1);
    if (lock < 0) fail("The launcher could not take this app's lock where it unpacks it.");

    uint64_t unpacking = 0, unpacked = 0;
    // The app is unpacked where it runs, with no rename of the finished directory (the Windows launcher's rename of it
    // failed once in 11 smoke runs, 12-17): the file `.unpacked` in it, written after everything else, says it is whole.
    char *wholeMark = (char *)allocate(PATH_MAX);
    snprintf(wholeMark, PATH_MAX, "%s/.unpacked", directory);
    if (access(wholeMark, F_OK) != 0) {
        // A run from a directory with a launcher and no mark, made by a launcher before the mark: whole, never removed under it.
        int built = access(launcher, X_OK) == 0;
        int held = built ? marker(directory, 1) : -1;
        int running = built && held < 0;
        if (held >= 0) {
            char *running_ = (char *)allocate(PATH_MAX);
            snprintf(running_, PATH_MAX, "%s.running", directory);
            unlink(running_);
            free(running_);
            close(held);
        }
        if (!running) {
            unpacking = now();
            // A directory of this name with no mark is what a stopped unpack or removal left: it goes first.
            removeTree(directory);
            unpack(file, offset, size, key, directory);
            int mark = open(wholeMark, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0644);
            if (mark < 0) {
                int why = errno;
                removeTree(directory);
                errno = why;
                fail("The launcher could not mark this app as unpacked.");
            }
            close(mark);
            unpacked = now();
        }
    }
    free(wholeMark);
    if (ownPath != NULL && access(ownPath, X_OK) != 0) fail("The app beside this program has no launcher for it.");
    // Marked as running from its directory until the app ends: held by this program, which waits for it.
    int marked = marker(directory, 0);
    if (marked < 0) fail("The launcher could not mark this app as running where it unpacks it.");

    utf8FileNames();
    // The app learns the program people start it by; when the person started it and the splash it takes the place of.
    setenv("TOOLKIT_SINGLE_FILE", self, 1);
    if (splashSize > 0) setenv("TOOLKIT_SPLASH_TIMES", times, 1);
    else unsetenv("TOOLKIT_SPLASH_TIMES");

    // A launch leaves its record in the apps directory (apps/launches/<name>), or there in the home a script or a test gave
    // it, so what it leaves is never taken for the person's: the JVM's crash log and heap dump go to the apps directory's, and
    // an end by a signal or a non-zero code is written down below, so a death with no stack still has data. It is there
    // from the app's start, so a launcher that is itself ended leaves it. A companion's run leaves none: it is a command in
    // its caller's terminal, where what it says is seen, and its exit code is its answer to the caller, who may ask many
    // times a minute.
    char *records = (char *)allocate(PATH_MAX);
    char *recordPath = (char *)allocate(PATH_MAX);
    char *home = (char *)allocate(PATH_MAX);
    snprintf(records, PATH_MAX, "%s/launches/%s", base, name);
    keptDirectories(records);
    if (givenHome(directory, name, home)) {
        snprintf(records, PATH_MAX, "%s/launches/%s", home, name);
        directories(records);
    }
    free(home);
    snprintf(recordPath, PATH_MAX, "%s/%ld.txt", records, (long)getpid());
    // The app learns its record, which its crash report takes in; a companion has none.
    if (ownPath == NULL) setenv("TOOLKIT_LAUNCH_RECORD", recordPath, 1);
    else unsetenv("TOOLKIT_LAUNCH_RECORD");
    // The directory of the app's temporary files, apps/temp/<name>, which its launcher's options name as java.io.tmpdir
    // (SingleFile): set for the app's own JVM, never through the environment, which every program it starts would inherit.
    char *temporary = (char *)allocate(PATH_MAX);
    snprintf(temporary, PATH_MAX, "%s/temp/%s", base, name);
    keptDirectories(temporary);
    // With the name of the claim the app makes as it starts, which says the launch and its splash are its own; with
    // none, the app takes neither, and the splash goes at once.
    const char *runtime = getenv("XDG_RUNTIME_DIR");
    int claimed = startClaim(runtime != NULL && runtime[0] == '/' ? runtime : NULL);
    if (!claimed) claimed = startClaim(temporary);
    char value[256];
    snprintf(value, sizeof(value), "%ld %llu %s", (long)getpid(), (unsigned long long)launched, claimPath);
    if (claimed) setenv("TOOLKIT_LAUNCHED", value, 1);
    else unsetenv("TOOLKIT_LAUNCHED");
    if (splashing) {
        pthread_mutex_lock(&splash.lock);
        while (!splash.ready) pthread_cond_wait(&splash.changed, &splash.lock);
        pthread_mutex_unlock(&splash.lock);
    }
    // Its thread takes the window down, and sets it to 0 then: set here, that thread would have no window left to destroy.
    if (splashing && !claimed) closeSplash();
    if (splashing && claimed && splash.window != 0) {
        snprintf(value, sizeof(value), "%lu %llu", splash.window, (unsigned long long)splash.shown);
        setenv("TOOLKIT_SPLASH", value, 1);
    } else {
        unsetenv("TOOLKIT_SPLASH");
    }

    struct sigaction handler;
    memset(&handler, 0, sizeof(handler));
    handler.sa_handler = passOn;
    sigemptyset(&handler.sa_mask);
    sigaction(SIGINT, &handler, NULL);
    sigaction(SIGTERM, &handler, NULL);
    sigaction(SIGHUP, &handler, NULL);
    sigaction(SIGQUIT, &handler, NULL);
    pid_t launcherPid = getpid();
    pid_t started = fork();
    if (started < 0) fail("The launcher could not start this app.");
    if (started == 0) {
        // The app ends with the launcher, however the launcher ends (as Windows' launcher's job ends it); its own
        // processes then end with it (toolkit.shell.OwnProcesses' keeper).
        prctl(PR_SET_PDEATHSIG, SIGKILL);
        if (getppid() != launcherPid) _exit(70);
        argv[0] = ownPath != NULL ? ownPath : launcher;
        execv(argv[0], argv);
        fprintf(stderr, "The launcher could not start this app.\n\n%s\n", strerror(errno));
        _exit(70);
    }
    child = started;
    FILE *running = ownPath == NULL ? fopen(recordPath, "w") : NULL;
    if (running != NULL) {
        fprintf(running, "app %s\nlauncher pid %ld\napp process: %ld\nstarted %llu\nrunning, or its launcher ended before it did\n", name, (long)getpid(), (long)started, (unsigned long long)launched);
        fclose(running);
    }
    reportStart(launched, splashing ? splash.shown : 0, unpacking, unpacked);
    close(file);

    removeOthers(base, name, directoryName);
    // What runs whose launcher was ended with them left, which no end of theirs tidied.
    if (kept) {
        char *ends = (char *)allocate(PATH_MAX);
        snprintf(ends, PATH_MAX, "%s/launches/%s", base, name);
        tidyRecords(ends, ENDS_KEPT, 0);
        free(ends);
    }
    flock(lock, LOCK_UN);
    close(lock);
    // What a launcher left beside this program before the app was kept in the home; a command asked many times a minute leaves it to the app.
    if (beside != NULL && ownPath == NULL) leaveBeside(beside, base, name);

    int status = 0;
    while (waitpid(started, &status, 0) < 0) {
        if (errno != EINTR) fail("The launcher lost the app it started.");
    }
    child = 0;
    closeSplash();
    // A claim no app took: its socket file goes with this program.
    if (claimPath[0] != 0) unlink(claimPath);
    int code = WIFEXITED(status) ? WEXITSTATUS(status) : WIFSIGNALED(status) ? 128 + WTERMSIG(status) : 70;
    if (code != 0 && ownPath == NULL) {
        FILE *record = fopen(recordPath, "w");
        if (record != NULL) {
            fprintf(record, "app %s\nlauncher pid %ld\napp process: %ld\nstarted %llu\n", name, (long)getpid(), (long)started, (unsigned long long)launched);
            if (WIFSIGNALED(status)) fprintf(record, "ended by signal %d (%s)%s\n", WTERMSIG(status), strsignal(WTERMSIG(status)),
                                             WCOREDUMP(status) ? ", core dumped" : "");
            else fprintf(record, "exit code %d\n", code);
            fprintf(record, "the JVM's crash log, where it wrote one, is %s/hs_err_pid<pid>.log\n", records);
            fclose(record);
        }
    } else if (ownPath == NULL) {
        unlink(recordPath);
    }
    if (kept) {
        close(marked);
        tidyEnd(base, name, lockPath);
    }
    return code;
}

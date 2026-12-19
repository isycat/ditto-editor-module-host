/*
 * Linux freedesktop thumbnailer helper (`toolkit-thumbnailer <launcher> <input> <output.png> <size>`).
 *
 * Fast 3-tier resolution matching Windows (`thumbnailer_win.c`) and macOS (`thumbnailer_mac.m`):
 *   1a. Embedded uncompressed `thumbnail.png` / `Metadata/thumbnail.png` inside ZIP archives (<1ms).
 *   1b. Per-user cache at `$XDG_CACHE_HOME/ditto/thumbnails/<sha256(path\nsize\nmtime)>.png` (<1ms).
 *   2.  Falls back to invoking `<launcher> --thumbnail <input> <output.png> <size>` on cache miss
 *       and populates the cache for subsequent file-manager views.
 */

#define _XOPEN_SOURCE 700
#define _POSIX_C_SOURCE 200809L
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

/* Minimal public-domain SHA-256 */
typedef struct {
    uint32_t state[8];
    uint64_t bitlen;
    uint8_t data[64];
    size_t datalen;
} Sha256Ctx;

static const uint32_t SHA256_K[64] = {
    0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
    0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
    0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
    0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
    0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
    0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
    0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
    0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
};

static inline uint32_t rotr32(uint32_t x, uint32_t n) { return (x >> n) | (x << (32 - n)); }

static void sha256_transform(Sha256Ctx *ctx, const uint8_t block[64]) {
    uint32_t m[64];
    for (int i = 0; i < 16; i++) {
        m[i] = ((uint32_t)block[i * 4] << 24) | ((uint32_t)block[i * 4 + 1] << 16) |
               ((uint32_t)block[i * 4 + 2] << 8) | (uint32_t)block[i * 4 + 3];
    }
    for (int i = 16; i < 64; i++) {
        uint32_t s0 = rotr32(m[i - 15], 7) ^ rotr32(m[i - 15], 18) ^ (m[i - 15] >> 3);
        uint32_t s1 = rotr32(m[i - 2], 17) ^ rotr32(m[i - 2], 19) ^ (m[i - 2] >> 10);
        m[i] = m[i - 16] + s0 + m[i - 7] + s1;
    }
    uint32_t a = ctx->state[0], b = ctx->state[1], c = ctx->state[2], d = ctx->state[3];
    uint32_t e = ctx->state[4], f = ctx->state[5], g = ctx->state[6], h = ctx->state[7];
    for (int i = 0; i < 64; i++) {
        uint32_t t1 = h + (rotr32(e, 6) ^ rotr32(e, 11) ^ rotr32(e, 25)) + ((e & f) ^ ((~e) & g)) + SHA256_K[i] + m[i];
        uint32_t t2 = (rotr32(a, 2) ^ rotr32(a, 13) ^ rotr32(a, 22)) + ((a & b) ^ (a & c) ^ (b & c));
        h = g; g = f; f = e; e = d + t1;
        d = c; c = b; b = a; a = t1 + t2;
    }
    ctx->state[0] += a; ctx->state[1] += b; ctx->state[2] += c; ctx->state[3] += d;
    ctx->state[4] += e; ctx->state[5] += f; ctx->state[6] += g; ctx->state[7] += h;
}

static void sha256_hex(const uint8_t *data, size_t len, char outHex[65]) {
    Sha256Ctx ctx;
    ctx.datalen = 0;
    ctx.bitlen = 0;
    ctx.state[0] = 0x6a09e667; ctx.state[1] = 0xbb67ae85; ctx.state[2] = 0x3c6ef372; ctx.state[3] = 0xa54ff53a;
    ctx.state[4] = 0x510e527f; ctx.state[5] = 0x9b05688c; ctx.state[6] = 0x1f83d9ab; ctx.state[7] = 0x5be0cd19;

    for (size_t i = 0; i < len; i++) {
        ctx.data[ctx.datalen++] = data[i];
        if (ctx.datalen == 64) {
            sha256_transform(&ctx, ctx.data);
            ctx.bitlen += 512;
            ctx.datalen = 0;
        }
    }
    ctx.bitlen += (uint64_t)ctx.datalen * 8;
    ctx.data[ctx.datalen++] = 0x80;
    if (ctx.datalen > 56) {
        while (ctx.datalen < 64) ctx.data[ctx.datalen++] = 0;
        sha256_transform(&ctx, ctx.data);
        ctx.datalen = 0;
    }
    while (ctx.datalen < 56) ctx.data[ctx.datalen++] = 0;
    for (int i = 7; i >= 0; i--) ctx.data[ctx.datalen++] = (uint8_t)((ctx.bitlen >> (i * 8)) & 0xFF);
    sha256_transform(&ctx, ctx.data);

    static const char hex[] = "0123456789abcdef";
    for (int i = 0; i < 8; i++) {
        for (int b = 3; b >= 0; b--) {
            uint8_t byte = (uint8_t)((ctx.state[i] >> (b * 8)) & 0xFF);
            outHex[(i * 4 + (3 - b)) * 2] = hex[(byte >> 4) & 0xF];
            outHex[(i * 4 + (3 - b)) * 2 + 1] = hex[byte & 0xF];
        }
    }
    outHex[64] = '\0';
}

static uint16_t rd16(const uint8_t *p) { return (uint16_t)p[0] | ((uint16_t)p[1] << 8); }
static uint32_t rd32(const uint8_t *p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }

static int ascii_ieq(const char *a, size_t alen, const char *b) {
    size_t blen = strlen(b);
    if (alen != blen) return 0;
    for (size_t i = 0; i < alen; i++) {
        char ca = a[i], cb = b[i];
        if (ca >= 'A' && ca <= 'Z') ca = (char)(ca + 32);
        if (cb >= 'A' && cb <= 'Z') cb = (char)(cb + 32);
        if (ca != cb) return 0;
    }
    return 1;
}

static int write_all_file(const char *path, const uint8_t *data, size_t len) {
    FILE *f = fopen(path, "wb");
    if (!f) return 0;
    size_t written = fwrite(data, 1, len, f);
    int closed = fclose(f);
    return written == len && closed == 0;
}

static int copy_file_bytes(const char *srcPath, const char *dstPath) {
    FILE *in = fopen(srcPath, "rb");
    if (!in) return 0;
    FILE *out = fopen(dstPath, "wb");
    if (!out) { fclose(in); return 0; }
    uint8_t buf[16384];
    size_t n;
    int ok = 1;
    while ((n = fread(buf, 1, sizeof(buf), in)) > 0) {
        if (fwrite(buf, 1, n, out) != n) { ok = 0; break; }
    }
    if (ferror(in)) ok = 0;
    fclose(in);
    if (fclose(out) != 0) ok = 0;
    return ok;
}

static int extract_zip_stored_thumbnail(const char *inputPath, const char *outputPath) {
    FILE *f = fopen(inputPath, "rb");
    if (!f) return 0;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return 0; }
    long fsize = ftell(f);
    if (fsize < 22 || fsize > (1L << 30)) { fclose(f); return 0; }

    uint8_t magic[4];
    if (fseek(f, 0, SEEK_SET) != 0 || fread(magic, 1, 4, f) != 4 || magic[0] != 'P' || magic[1] != 'K') {
        fclose(f);
        return 0;
    }

    size_t tailLen = (size_t)(fsize < 65558 ? fsize : 65558);
    uint8_t *tail = (uint8_t *)malloc(tailLen);
    if (!tail) { fclose(f); return 0; }
    if (fseek(f, fsize - (long)tailLen, SEEK_SET) != 0 || fread(tail, 1, tailLen, f) != tailLen) {
        free(tail);
        fclose(f);
        return 0;
    }

    int eocd = -1;
    for (int i = (int)tailLen - 22; i >= 0; i--) {
        if (rd32(tail + i) == 0x06054b50U) { eocd = i; break; }
    }
    if (eocd < 0) { free(tail); fclose(f); return 0; }
    uint32_t cdSize = rd32(tail + eocd + 12);
    uint32_t cdOff = rd32(tail + eocd + 16);
    free(tail);
    if (cdSize == 0 || cdSize > 4 * 1024 * 1024 || (long)cdOff + (long)cdSize > fsize) { fclose(f); return 0; }

    uint8_t *cd = (uint8_t *)malloc(cdSize);
    if (!cd) { fclose(f); return 0; }
    if (fseek(f, (long)cdOff, SEEK_SET) != 0 || fread(cd, 1, cdSize, f) != cdSize) { free(cd); fclose(f); return 0; }

    uint32_t pos = 0, localOff = 0, compSize = 0;
    int found = 0;
    while (pos + 46 <= cdSize) {
        if (rd32(cd + pos) != 0x02014b50U) break;
        uint16_t method = rd16(cd + pos + 10);
        uint32_t csz = rd32(cd + pos + 20);
        uint16_t nlen = rd16(cd + pos + 28);
        uint16_t elen = rd16(cd + pos + 30);
        uint16_t clen = rd16(cd + pos + 32);
        uint32_t loff = rd32(cd + pos + 42);
        if (pos + 46 + nlen > cdSize) break;
        const char *name = (const char *)(cd + pos + 46);
        if (method == 0 && csz > 8 && csz <= 8 * 1024 * 1024 &&
            (ascii_ieq(name, nlen, "thumbnail.png") ||
             ascii_ieq(name, nlen, "Metadata/thumbnail.png") ||
             ascii_ieq(name, nlen, "Thumbnails/thumbnail.png"))) {
            localOff = loff;
            compSize = csz;
            found = 1;
            break;
        }
        pos += 46U + nlen + elen + clen;
    }
    free(cd);
    if (!found) { fclose(f); return 0; }

    uint8_t lfh[30];
    if (fseek(f, (long)localOff, SEEK_SET) != 0 || fread(lfh, 1, 30, f) != 30 || rd32(lfh) != 0x04034b50U) {
        fclose(f);
        return 0;
    }
    long dataOff = (long)localOff + 30 + rd16(lfh + 26) + rd16(lfh + 28);
    if (dataOff + (long)compSize > fsize) { fclose(f); return 0; }
    uint8_t *png = (uint8_t *)malloc(compSize);
    if (!png) { fclose(f); return 0; }
    int ok = fseek(f, dataOff, SEEK_SET) == 0 && fread(png, 1, compSize, f) == compSize && write_all_file(outputPath, png, compSize);
    free(png);
    fclose(f);
    return ok;
}

static void mkdir_p(const char *path) {
    char tmp[PATH_MAX];
    size_t len = strlen(path);
    if (len == 0 || len >= sizeof(tmp)) return;
    memcpy(tmp, path, len + 1);
    for (char *p = tmp + 1; *p; p++) {
        if (*p == '/') {
            *p = '\0';
            mkdir(tmp, 0755);
            *p = '/';
        }
    }
    mkdir(tmp, 0755);
}

int main(int argc, char **argv) {
    if (argc != 5) return 2;
    const char *launcher = argv[1];
    const char *inputPath = argv[2];
    const char *outputPath = argv[3];
    const char *sizeArg = argv[4];

    /* Tier 1a: embedded ZIP thumbnail.png */
    if (extract_zip_stored_thumbnail(inputPath, outputPath)) return 0;

    /* Tier 1b: per-user cache */
    char resolved[PATH_MAX];
    const char *canon = realpath(inputPath, resolved) ? resolved : inputPath;
    struct stat st;
    if (stat(canon, &st) != 0) return 1;

    char payload[PATH_MAX + 64];
    int plen = snprintf(payload, sizeof(payload), "%s\n%lld\n%lld", canon, (long long)st.st_size, (long long)st.st_mtime);
    if (plen <= 0 || (size_t)plen >= sizeof(payload)) return 1;

    char hex[65];
    sha256_hex((const uint8_t *)payload, (size_t)plen, hex);

    const char *xdgCache = getenv("XDG_CACHE_HOME");
    const char *home = getenv("HOME");
    char cacheDir[PATH_MAX];
    char cacheFile[PATH_MAX];
    int hasCache = 0;
    if (xdgCache && xdgCache[0] != '\0') {
        hasCache = snprintf(cacheDir, sizeof(cacheDir), "%s/ditto/thumbnails", xdgCache) > 0;
    } else if (home && home[0] != '\0') {
        hasCache = snprintf(cacheDir, sizeof(cacheDir), "%s/.cache/ditto/thumbnails", home) > 0;
    }
    if (hasCache && snprintf(cacheFile, sizeof(cacheFile), "%s/%s.png", cacheDir, hex) > 0) {
        if (access(cacheFile, R_OK) == 0 && copy_file_bytes(cacheFile, outputPath)) {
            return 0;
        }
    }

    /* Tier 2: invoke app launcher `--thumbnail <input> <output> <size>` */
    pid_t pid = fork();
    if (pid < 0) return 1;
    if (pid == 0) {
        char *args[] = { (char *)launcher, (char *)"--thumbnail", (char *)inputPath, (char *)outputPath, (char *)sizeArg, NULL };
        execv(launcher, args);
        _exit(127);
    }
    int status = 0;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno != EINTR) return 1;
    }
    if (!WIFEXITED(status) || WEXITSTATUS(status) != 0) return 1;

    if (hasCache && access(outputPath, R_OK) == 0) {
        mkdir_p(cacheDir);
        char tmpCache[PATH_MAX];
        if (snprintf(tmpCache, sizeof(tmpCache), "%s/%s.%d.tmp.png", cacheDir, hex, (int)getpid()) > 0) {
            if (copy_file_bytes(outputPath, tmpCache)) {
                if (rename(tmpCache, cacheFile) != 0) unlink(tmpCache);
            }
        }
    }
    return 0;
}

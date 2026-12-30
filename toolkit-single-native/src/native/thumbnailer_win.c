/*
 * Windows Shell IThumbnailProvider COM server (toolkit-thumbnailer.dll) for ditto apps.
 *
 * Per-user (HKCU) zero-admin thumbnailer supporting:
 *   1a. Instant in-process extraction of uncompressed `thumbnail.png` / `Metadata/thumbnail.png` from ZIP containers.
 *   1b. Instant per-user disk cache at `%USERPROFILE%\.ditto\thumbnails\<sha256(path\nsize\nmtime)>.png`,
 *       the directory toolkit.shell.WindowsThumbnailer names, kept within MOST_BYTES.
 *   2.  On-demand invocation of the extension's registered `HKCU\Software\Classes\<ProgId>\ThumbnailCommand`
 *       (e.g. `"...\dittoCAD.exe" --thumbnail "%1" "%2" %3`) on cache miss, caching the PNG for future views.
 *
 * Decodes PNGs via Windows built-in WIC (windowscodecs.dll) into a 32-bit premultiplied ARGB HBITMAP.
 * Zero third-party DLL dependencies.
 */

#define COBJMACROS
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <objbase.h>
#include <shobjidl.h>
#include <thumbcache.h>
#include <wincodec.h>
#include <bcrypt.h>
#include <shlwapi.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

/* {D1770A01-7468-4D62-9A50-697379636174} */
static const GUID CLSID_DittoThumb = {
    0xD1770A01, 0x7468, 0x4D62, { 0x9A, 0x50, 0x69, 0x73, 0x79, 0x63, 0x61, 0x74 }
};

static const GUID LOCAL_IID_IUnknown = {
    0x00000000, 0x0000, 0x0000, { 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46 }
};
static const GUID LOCAL_IID_IClassFactory = {
    0x00000001, 0x0000, 0x0000, { 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46 }
};
static const GUID LOCAL_IID_IInitializeWithItem = {
    0x7f73be3f, 0xfb79, 0x493c, { 0xa6, 0xc7, 0x7e, 0xe1, 0x4e, 0x24, 0x58, 0x41 }
};
static const GUID LOCAL_IID_IInitializeWithFile = {
    0xb7d14566, 0x0509, 0x4cce, { 0xa7, 0x1f, 0x0a, 0x55, 0x42, 0x33, 0xbd, 0x9b }
};
static const GUID LOCAL_IID_IThumbnailProvider = {
    0xe357fccd, 0xa995, 0x4576, { 0xb0, 0x1f, 0x23, 0x46, 0x30, 0x15, 0x4e, 0x96 }
};
static const GUID LOCAL_CLSID_WICImagingFactory = {
    0xcacaf262, 0x9370, 0x4615, { 0xa1, 0x3b, 0x9f, 0x55, 0x39, 0xda, 0x4c, 0x0a }
};
static const GUID LOCAL_IID_IWICImagingFactory = {
    0xec5ec8a9, 0xc395, 0x4314, { 0x9c, 0x77, 0x54, 0xd7, 0xa9, 0x35, 0xff, 0x70 }
};
static const GUID LOCAL_GUID_WICPixelFormat32bppPBGRA = {
    0x6fddc324, 0x4e03, 0x4bfe, { 0xb1, 0x85, 0x3d, 0x77, 0x76, 0x8d, 0xc9, 0x10 }
};

/*
 * This library's version, read out of the file by toolkit.shell.WindowsThumbnailer: programs with different versions of the
 * host share one library, and none replaces a newer one. Raise it with every change here. 1 had none, and kept its
 * previews in the application data directory.
 */
#define VERSION "toolkit-thumbnailer version 2"
static const volatile char g_version[] = VERSION;

static volatile LONG g_dllRefs = 0;

static int guid_eq(const GUID *a, const GUID *b) {
    return memcmp(a, b, sizeof(GUID)) == 0;
}

static uint16_t rd16(const uint8_t *p) {
    return (uint16_t)p[0] | ((uint16_t)p[1] << 8);
}

static uint32_t rd32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static int ascii_ieq(const char *a, size_t alen, const char *b) {
    size_t blen = strlen(b);
    if (alen != blen) return 0;
    for (size_t i = 0; i < alen; i++) {
        char ca = a[i];
        char cb = b[i];
        if (ca >= 'A' && ca <= 'Z') ca = (char)(ca + 32);
        if (cb >= 'A' && cb <= 'Z') cb = (char)(cb + 32);
        if (ca != cb) return 0;
    }
    return 1;
}

/* Tier 1a: extract an uncompressed (STORED) thumbnail.png / Metadata/thumbnail.png from a ZIP container. */
static uint8_t *extract_zip_stored_thumbnail(HANDLE hFile, uint32_t *outLen) {
    LARGE_INTEGER fsize;
    if (!GetFileSizeEx(hFile, &fsize) || fsize.QuadPart < 22 || fsize.QuadPart > (1LL << 30)) return NULL;

    /* Quick ZIP magic check */
    uint8_t magic[4];
    DWORD got = 0;
    LARGE_INTEGER zero = { .QuadPart = 0 };
    if (!SetFilePointerEx(hFile, zero, NULL, FILE_BEGIN)) return NULL;
    if (!ReadFile(hFile, magic, 4, &got, NULL) || got != 4) return NULL;
    if (magic[0] != 'P' || magic[1] != 'K') return NULL;

    DWORD tailLen = (DWORD)(fsize.QuadPart < 65558 ? fsize.QuadPart : 65558);
    uint8_t *tail = (uint8_t *)malloc(tailLen);
    if (!tail) return NULL;
    LARGE_INTEGER tailPos = { .QuadPart = fsize.QuadPart - tailLen };
    if (!SetFilePointerEx(hFile, tailPos, NULL, FILE_BEGIN) || !ReadFile(hFile, tail, tailLen, &got, NULL) || got != tailLen) {
        free(tail);
        return NULL;
    }

    int eocd = -1;
    for (int i = (int)tailLen - 22; i >= 0; i--) {
        if (rd32(tail + i) == 0x06054b50U) {
            eocd = i;
            break;
        }
    }
    if (eocd < 0) {
        free(tail);
        return NULL;
    }

    uint32_t cdSize = rd32(tail + eocd + 12);
    uint32_t cdOffset = rd32(tail + eocd + 16);
    free(tail);
    if (cdSize == 0 || cdSize > 4 * 1024 * 1024 || (int64_t)cdOffset + cdSize > fsize.QuadPart) return NULL;

    uint8_t *cd = (uint8_t *)malloc(cdSize);
    if (!cd) return NULL;
    LARGE_INTEGER cdPos = { .QuadPart = (LONGLONG)cdOffset };
    if (!SetFilePointerEx(hFile, cdPos, NULL, FILE_BEGIN) || !ReadFile(hFile, cd, cdSize, &got, NULL) || got != cdSize) {
        free(cd);
        return NULL;
    }

    uint32_t pos = 0;
    uint32_t foundLocalOff = 0;
    uint32_t foundCompSize = 0;
    int found = 0;
    while (pos + 46 <= cdSize) {
        if (rd32(cd + pos) != 0x02014b50U) break;
        uint16_t method = rd16(cd + pos + 10);
        uint32_t compSize = rd32(cd + pos + 20);
        uint16_t nameLen = rd16(cd + pos + 28);
        uint16_t extraLen = rd16(cd + pos + 30);
        uint16_t commentLen = rd16(cd + pos + 32);
        uint32_t localOff = rd32(cd + pos + 42);
        if (pos + 46 + nameLen > cdSize) break;
        const char *name = (const char *)(cd + pos + 46);
        if (method == 0 && compSize > 8 && compSize <= 8 * 1024 * 1024 &&
            (ascii_ieq(name, nameLen, "thumbnail.png") ||
             ascii_ieq(name, nameLen, "Metadata/thumbnail.png") ||
             ascii_ieq(name, nameLen, "Thumbnails/thumbnail.png"))) {
            foundLocalOff = localOff;
            foundCompSize = compSize;
            found = 1;
            break;
        }
        pos += 46U + nameLen + extraLen + commentLen;
    }
    free(cd);
    if (!found) return NULL;

    uint8_t lfh[30];
    LARGE_INTEGER lfhPos = { .QuadPart = (LONGLONG)foundLocalOff };
    if (!SetFilePointerEx(hFile, lfhPos, NULL, FILE_BEGIN) || !ReadFile(hFile, lfh, 30, &got, NULL) || got != 30) return NULL;
    if (rd32(lfh) != 0x04034b50U) return NULL;
    uint16_t lNameLen = rd16(lfh + 26);
    uint16_t lExtraLen = rd16(lfh + 28);
    LARGE_INTEGER dataPos = { .QuadPart = (LONGLONG)foundLocalOff + 30 + lNameLen + lExtraLen };
    if (dataPos.QuadPart + foundCompSize > fsize.QuadPart) return NULL;

    uint8_t *png = (uint8_t *)malloc(foundCompSize);
    if (!png) return NULL;
    if (!SetFilePointerEx(hFile, dataPos, NULL, FILE_BEGIN) || !ReadFile(hFile, png, foundCompSize, &got, NULL) || got != foundCompSize) {
        free(png);
        return NULL;
    }
    *outLen = foundCompSize;
    return png;
}

static int sha256_hex(const uint8_t *data, size_t len, wchar_t outHex[65]) {
    BCRYPT_ALG_HANDLE hAlg = NULL;
    BCRYPT_HASH_HANDLE hHash = NULL;
    uint8_t hash[32];
    int ok = 0;

    if (BCryptOpenAlgorithmProvider(&hAlg, BCRYPT_SHA256_ALGORITHM, NULL, 0) == 0) {
        if (BCryptCreateHash(hAlg, &hHash, NULL, 0, NULL, 0, 0) == 0) {
            if (BCryptHashData(hHash, (PUCHAR)data, (ULONG)len, 0) == 0 &&
                BCryptFinishHash(hHash, hash, sizeof(hash), 0) == 0) {
                static const wchar_t hex[] = L"0123456789abcdef";
                for (int i = 0; i < 32; i++) {
                    outHex[i * 2] = hex[(hash[i] >> 4) & 0xF];
                    outHex[i * 2 + 1] = hex[hash[i] & 0xF];
                }
                outHex[64] = L'\0';
                ok = 1;
            }
            BCryptDestroyHash(hHash);
        }
        BCryptCloseAlgorithmProvider(hAlg, 0);
    }
    return ok;
}

/* The directory in the person's home that every program shares. */
#define SHARED L"\\.ditto"

static int build_cache_paths(const wchar_t *filePath, HANDLE hFile, wchar_t *cacheDirOut, size_t dirCap, wchar_t *cacheFileOut, size_t fileCap) {
    wchar_t home[MAX_PATH];
    DWORD n = GetEnvironmentVariableW(L"USERPROFILE", home, MAX_PATH);
    if (n == 0 || n >= MAX_PATH) return 0;

    if (_snwprintf(cacheDirOut, dirCap, L"%ls" SHARED L"\\thumbnails", home) < 0) return 0;

    wchar_t realPath[2048];
    DWORD rlen = GetFinalPathNameByHandleW(hFile, realPath, 2048, FILE_NAME_NORMALIZED);
    const wchar_t *src = (rlen > 0 && rlen < 2048) ? realPath : filePath;
    if (wcsncmp(src, L"\\\\?\\", 4) == 0) src += 4;

    wchar_t norm[2048];
    size_t j = 0;
    for (; src[j] != L'\0' && j + 1 < 2048; j++) {
        wchar_t c = src[j];
        if (c == L'/') c = L'\\';
        if (c >= L'A' && c <= L'Z') c = (wchar_t)(c + 32);
        norm[j] = c;
    }
    norm[j] = L'\0';

    BY_HANDLE_FILE_INFORMATION info;
    if (!GetFileInformationByHandle(hFile, &info)) return 0;
    uint64_t sizeBytes = ((uint64_t)info.nFileSizeHigh << 32) | (uint64_t)info.nFileSizeLow;
    uint64_t ft = ((uint64_t)info.ftLastWriteTime.dwHighDateTime << 32) | (uint64_t)info.ftLastWriteTime.dwLowDateTime;
    int64_t mtimeSec = (ft >= 116444736000000000ULL) ? (int64_t)((ft - 116444736000000000ULL) / 10000000ULL) : 0;

    int utf8Len = WideCharToMultiByte(CP_UTF8, 0, norm, -1, NULL, 0, NULL, NULL);
    if (utf8Len <= 0) return 0;
    char *payload = (char *)malloc((size_t)utf8Len + 64);
    if (!payload) return 0;
    WideCharToMultiByte(CP_UTF8, 0, norm, -1, payload, utf8Len, NULL, NULL);
    size_t plen = strlen(payload);
    int tail = snprintf(payload + plen, 64, "\n%llu\n%lld", (unsigned long long)sizeBytes, (long long)mtimeSec);
    if (tail < 0) {
        free(payload);
        return 0;
    }

    wchar_t hex[65];
    int ok = sha256_hex((const uint8_t *)payload, plen + (size_t)tail, hex);
    free(payload);
    if (!ok) return 0;

    return _snwprintf(cacheFileOut, fileCap, L"%ls\\%ls.png", cacheDirOut, hex) > 0;
}

static int read_reg_sz(HKEY root, const wchar_t *subkey, const wchar_t *valueName, wchar_t *out, DWORD outChars) {
    DWORD cb = outChars * (DWORD)sizeof(wchar_t);
    DWORD type = 0;
    LONG rc = RegGetValueW(root, subkey, valueName, RRF_RT_REG_SZ | RRF_RT_REG_EXPAND_SZ, &type, out, &cb);
    return rc == ERROR_SUCCESS && out[0] != L'\0';
}

static int read_thumbnail_command_for_progid(const wchar_t *progId, wchar_t *out, DWORD outChars) {
    if (!progId || progId[0] == L'\0') return 0;
    wchar_t cmdKey[320];
    if (_snwprintf(cmdKey, 320, L"Software\\Classes\\%ls\\ThumbnailCommand", progId) < 0) return 0;
    return read_reg_sz(HKEY_CURRENT_USER, cmdKey, NULL, out, outChars);
}

static int find_thumbnail_command(const wchar_t *dot, wchar_t *out, DWORD outChars) {
    wchar_t progId[256];
    /* 1. Explicit per-user UserChoice ProgId */
    wchar_t choiceKey[320];
    if (_snwprintf(choiceKey, 320, L"Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts\\%ls\\UserChoice", dot) > 0 &&
        read_reg_sz(HKEY_CURRENT_USER, choiceKey, L"ProgId", progId, 256) &&
        read_thumbnail_command_for_progid(progId, out, outChars)) {
        return 1;
    }
    /* 2. Extension's default HKCU ProgId */
    wchar_t extKey[256];
    if (_snwprintf(extKey, 256, L"Software\\Classes\\%ls", dot) > 0 &&
        read_reg_sz(HKEY_CURRENT_USER, extKey, NULL, progId, 256) &&
        read_thumbnail_command_for_progid(progId, out, outChars)) {
        return 1;
    }
    /* 3. Any ProgId listed in OpenWithProgids (e.g. opt-in plugin types where takesDefault = false) */
    wchar_t owpKey[320];
    if (_snwprintf(owpKey, 320, L"Software\\Classes\\%ls\\OpenWithProgids", dot) > 0) {
        HKEY hk = NULL;
        if (RegOpenKeyExW(HKEY_CURRENT_USER, owpKey, 0, KEY_READ, &hk) == ERROR_SUCCESS) {
            for (DWORD idx = 0; ; idx++) {
                DWORD nameLen = 256;
                LONG rc = RegEnumValueW(hk, idx, progId, &nameLen, NULL, NULL, NULL, NULL);
                if (rc != ERROR_SUCCESS) break;
                if (read_thumbnail_command_for_progid(progId, out, outChars)) {
                    RegCloseKey(hk);
                    return 1;
                }
            }
            RegCloseKey(hk);
        }
    }
    return 0;
}

#define MOST_BYTES (64ULL * 1024 * 1024)
#define A_DAY (24ULL * 60 * 60 * 10000000)

typedef struct Kept {
    uint64_t size;
    uint64_t modified;
    wchar_t name[128];
} Kept;

static int older(const void *a, const void *b) {
    uint64_t x = ((const Kept *)a)->modified, y = ((const Kept *)b)->modified;
    return x < y ? -1 : x > y;
}

/* Whether a file is a preview, `<64 hex>.png`, or one half written (`unfinished`), `<64 hex>.png.<process>.tmp.png` or `thumb-*.tmp`. */
static int is_preview(const wchar_t *name, int *unfinished) {
    size_t length = wcslen(name);
    *unfinished = 0;
    if (length > 10 && wcsncmp(name, L"thumb-", 6) == 0 && wcscmp(name + length - 4, L".tmp") == 0) return *unfinished = 1;
    for (int i = 0; i < 64; i++) {
        if (!((name[i] >= L'0' && name[i] <= L'9') || (name[i] >= L'a' && name[i] <= L'f'))) return 0;
    }
    if (wcscmp(name + 64, L".png") == 0) return 1;
    if (wcsncmp(name + 64, L".png.", 5) != 0 || wcscmp(name + length - 8, L".tmp.png") != 0) return 0;
    return *unfinished = 1;
}

/*
 * Keeps the previews within MOST_BYTES: past it, the oldest go until a quarter of that is free again. One left half written
 * by a run that ended goes after a day. As toolkit.shell.ThumbnailCache does (prune).
 */
static void prune(const wchar_t *cacheDir) {
    wchar_t path[2048];
    if (_snwprintf(path, 2048, L"%ls\\*", cacheDir) < 0) return;
    WIN32_FIND_DATAW found;
    HANDLE search = FindFirstFileW(path, &found);
    if (search == INVALID_HANDLE_VALUE) return;
    FILETIME time;
    GetSystemTimeAsFileTime(&time);
    uint64_t now = ((uint64_t)time.dwHighDateTime << 32) | time.dwLowDateTime;
    Kept *kept = NULL;
    size_t count = 0, room = 0;
    uint64_t total = 0;
    do {
        int unfinished;
        if ((found.dwFileAttributes & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT)) || !is_preview(found.cFileName, &unfinished)) continue;
        uint64_t modified = ((uint64_t)found.ftLastWriteTime.dwHighDateTime << 32) | found.ftLastWriteTime.dwLowDateTime;
        if (unfinished) {
            if (now > modified + A_DAY && _snwprintf(path, 2048, L"%ls\\%ls", cacheDir, found.cFileName) > 0) DeleteFileW(path);
            continue;
        }
        if (count == room) {
            size_t more = room ? room * 2 : 256;
            Kept *grown = (Kept *)realloc(kept, more * sizeof(Kept));
            if (!grown) break;
            kept = grown;
            room = more;
        }
        kept[count].size = ((uint64_t)found.nFileSizeHigh << 32) | found.nFileSizeLow;
        kept[count].modified = modified;
        wcscpy(kept[count].name, found.cFileName); /* 68 characters, as is_preview has it. */
        total += kept[count++].size;
    } while (FindNextFileW(search, &found));
    FindClose(search);
    if (total > MOST_BYTES) {
        qsort(kept, count, sizeof(Kept), older);
        for (size_t i = 0; i < count && total > MOST_BYTES / 4 * 3; i++) {
            if (_snwprintf(path, 2048, L"%ls\\%ls", cacheDir, kept[i].name) > 0 && DeleteFileW(path)) total -= kept[i].size;
        }
    }
    free(kept);
}

/* Tier 2: lookup HKCU\Software\Classes\<ProgId>\ThumbnailCommand and run it hidden to populate the cache. */
static int run_registered_thumbnailer(const wchar_t *filePath, const wchar_t *cacheDir, const wchar_t *cacheFile, UINT cx) {
    const wchar_t *dot = wcsrchr(filePath, L'.');
    if (!dot || dot[1] == L'\0') return 0;

    wchar_t tmpl[2048];
    if (!find_thumbnail_command(dot, tmpl, 2048)) return 0;

    /* Ensure cache parent directory exists */
    wchar_t home[MAX_PATH];
    DWORD n = GetEnvironmentVariableW(L"USERPROFILE", home, MAX_PATH);
    if (n > 0 && n < MAX_PATH) {
        wchar_t parent[MAX_PATH + 16];
        if (_snwprintf(parent, MAX_PATH + 16, L"%ls" SHARED, home) > 0) CreateDirectoryW(parent, NULL);
    }
    CreateDirectoryW(cacheDir, NULL);

    wchar_t tmpFile[2048];
    if (_snwprintf(tmpFile, 2048, L"%ls.%lu.tmp.png", cacheFile, (unsigned long)GetCurrentProcessId()) < 0) return 0;

    UINT targetSize = cx < 256 ? 256 : (cx > 512 ? 512 : cx);
    wchar_t sizeStr[16];
    _snwprintf(sizeStr, 16, L"%u", targetSize);

    /* Expand %1 (input), %2 (temp output), %3 (size) */
    wchar_t cmdLine[8192];
    size_t outIdx = 0;
    for (size_t i = 0; tmpl[i] != L'\0' && outIdx + 2 < 8192; i++) {
        if (tmpl[i] == L'%' && (tmpl[i + 1] == L'1' || tmpl[i + 1] == L'2' || tmpl[i + 1] == L'3')) {
            const wchar_t *rep = (tmpl[i + 1] == L'1') ? filePath : (tmpl[i + 1] == L'2' ? tmpFile : sizeStr);
            size_t rlen = wcslen(rep);
            if (outIdx + rlen + 1 >= 8192) return 0;
            memcpy(cmdLine + outIdx, rep, rlen * sizeof(wchar_t));
            outIdx += rlen;
            i++;
        } else {
            cmdLine[outIdx++] = tmpl[i];
        }
    }
    cmdLine[outIdx] = L'\0';

    STARTUPINFOW si;
    PROCESS_INFORMATION pi;
    ZeroMemory(&si, sizeof(si));
    ZeroMemory(&pi, sizeof(pi));
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;

    if (!CreateProcessW(NULL, cmdLine, NULL, NULL, FALSE, CREATE_NO_WINDOW, NULL, NULL, &si, &pi)) {
        DeleteFileW(tmpFile);
        return 0;
    }

    DWORD waitRes = WaitForSingleObject(pi.hProcess, 12000);
    DWORD exitCode = 1;
    if (waitRes == WAIT_OBJECT_0) {
        GetExitCodeProcess(pi.hProcess, &exitCode);
    } else {
        TerminateProcess(pi.hProcess, 1);
    }
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);

    if (exitCode != 0 || GetFileAttributesW(tmpFile) == INVALID_FILE_ATTRIBUTES) {
        DeleteFileW(tmpFile);
        return 0;
    }

    if (!MoveFileExW(tmpFile, cacheFile, MOVEFILE_REPLACE_EXISTING)) {
        DeleteFileW(tmpFile);
        return 0;
    }
    prune(cacheDir);
    return 1;
}

static HRESULT decode_wic_source_to_hbitmap(IWICImagingFactory *factory, IWICBitmapFrameDecode *frame, UINT cx, HBITMAP *phbmp, WTS_ALPHATYPE *pdwAlpha) {
    UINT srcW = 0, srcH = 0;
    HRESULT hr = IWICBitmapFrameDecode_GetSize(frame, &srcW, &srcH);
    if (FAILED(hr) || srcW == 0 || srcH == 0) return E_FAIL;

    UINT dstW = srcW;
    UINT dstH = srcH;
    if (cx > 0 && (srcW > cx || srcH > cx)) {
        if (srcW >= srcH) {
            dstW = cx;
            dstH = (UINT)(((uint64_t)srcH * cx + srcW / 2) / srcW);
        } else {
            dstH = cx;
            dstW = (UINT)(((uint64_t)srcW * cx + srcH / 2) / srcH);
        }
        if (dstW == 0) dstW = 1;
        if (dstH == 0) dstH = 1;
    }

    IWICBitmapSource *source = (IWICBitmapSource *)frame;
    IWICBitmapScaler *scaler = NULL;
    if (dstW != srcW || dstH != srcH) {
        hr = IWICImagingFactory_CreateBitmapScaler(factory, &scaler);
        if (SUCCEEDED(hr)) {
            hr = IWICBitmapScaler_Initialize(scaler, source, dstW, dstH, WICBitmapInterpolationModeFant);
            if (SUCCEEDED(hr)) source = (IWICBitmapSource *)scaler;
        }
    }

    IWICFormatConverter *converter = NULL;
    if (SUCCEEDED(hr)) {
        hr = IWICImagingFactory_CreateFormatConverter(factory, &converter);
    }
    if (SUCCEEDED(hr)) {
        hr = IWICFormatConverter_Initialize(
            converter, source, &LOCAL_GUID_WICPixelFormat32bppPBGRA,
            WICBitmapDitherTypeNone, NULL, 0.0, WICBitmapPaletteTypeCustom
        );
    }

    if (SUCCEEDED(hr)) {
        BITMAPINFO bmi;
        ZeroMemory(&bmi, sizeof(bmi));
        bmi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
        bmi.bmiHeader.biWidth = (LONG)dstW;
        bmi.bmiHeader.biHeight = -(LONG)dstH; /* top-down DIB */
        bmi.bmiHeader.biPlanes = 1;
        bmi.bmiHeader.biBitCount = 32;
        bmi.bmiHeader.biCompression = BI_RGB;

        void *bits = NULL;
        HBITMAP hbmp = CreateDIBSection(NULL, &bmi, DIB_RGB_COLORS, &bits, NULL, 0);
        if (!hbmp || !bits) {
            hr = E_OUTOFMEMORY;
        } else {
            UINT stride = dstW * 4;
            UINT bufSize = stride * dstH;
            hr = IWICFormatConverter_CopyPixels(converter, NULL, stride, bufSize, (BYTE *)bits);
            if (SUCCEEDED(hr)) {
                *phbmp = hbmp;
                *pdwAlpha = WTSAT_ARGB;
            } else {
                DeleteObject(hbmp);
            }
        }
    }

    if (converter) IWICFormatConverter_Release(converter);
    if (scaler) IWICBitmapScaler_Release(scaler);
    return hr;
}

static HRESULT decode_png_memory(const uint8_t *bytes, uint32_t len, UINT cx, HBITMAP *phbmp, WTS_ALPHATYPE *pdwAlpha) {
    IStream *stream = SHCreateMemStream(bytes, len);
    if (!stream) return E_OUTOFMEMORY;

    IWICImagingFactory *factory = NULL;
    HRESULT hr = CoCreateInstance(&LOCAL_CLSID_WICImagingFactory, NULL, CLSCTX_INPROC_SERVER, &LOCAL_IID_IWICImagingFactory, (void **)&factory);
    if (SUCCEEDED(hr)) {
        IWICBitmapDecoder *decoder = NULL;
        hr = IWICImagingFactory_CreateDecoderFromStream(factory, stream, NULL, WICDecodeMetadataCacheOnDemand, &decoder);
        if (SUCCEEDED(hr)) {
            IWICBitmapFrameDecode *frame = NULL;
            hr = IWICBitmapDecoder_GetFrame(decoder, 0, &frame);
            if (SUCCEEDED(hr)) {
                hr = decode_wic_source_to_hbitmap(factory, frame, cx, phbmp, pdwAlpha);
                IWICBitmapFrameDecode_Release(frame);
            }
            IWICBitmapDecoder_Release(decoder);
        }
        IWICImagingFactory_Release(factory);
    }
    IStream_Release(stream);
    return hr;
}

static HRESULT decode_png_file(const wchar_t *pngPath, UINT cx, HBITMAP *phbmp, WTS_ALPHATYPE *pdwAlpha) {
    IWICImagingFactory *factory = NULL;
    HRESULT hr = CoCreateInstance(&LOCAL_CLSID_WICImagingFactory, NULL, CLSCTX_INPROC_SERVER, &LOCAL_IID_IWICImagingFactory, (void **)&factory);
    if (SUCCEEDED(hr)) {
        IWICBitmapDecoder *decoder = NULL;
        hr = IWICImagingFactory_CreateDecoderFromFilename(factory, pngPath, NULL, GENERIC_READ, WICDecodeMetadataCacheOnDemand, &decoder);
        if (SUCCEEDED(hr)) {
            IWICBitmapFrameDecode *frame = NULL;
            hr = IWICBitmapDecoder_GetFrame(decoder, 0, &frame);
            if (SUCCEEDED(hr)) {
                hr = decode_wic_source_to_hbitmap(factory, frame, cx, phbmp, pdwAlpha);
                IWICBitmapFrameDecode_Release(frame);
            }
            IWICBitmapDecoder_Release(decoder);
        }
        IWICImagingFactory_Release(factory);
    }
    return hr;
}

/* COM object implementing IThumbnailProvider + IInitializeWithItem + IInitializeWithFile */
typedef struct DittoThumbObj {
    IThumbnailProvider thumb;
    IInitializeWithItem initItem;
    IInitializeWithFile initFile;
    volatile LONG refs;
    wchar_t *filePath;
} DittoThumbObj;

static DittoThumbObj *from_thumb(IThumbnailProvider *p) { return (DittoThumbObj *)p; }
static DittoThumbObj *from_item(IInitializeWithItem *p) { return (DittoThumbObj *)((char *)p - offsetof(DittoThumbObj, initItem)); }
static DittoThumbObj *from_file(IInitializeWithFile *p) { return (DittoThumbObj *)((char *)p - offsetof(DittoThumbObj, initFile)); }

static HRESULT obj_qi(DittoThumbObj *self, REFIID riid, void **ppv) {
    if (!ppv) return E_POINTER;
    *ppv = NULL;
    if (guid_eq(riid, &LOCAL_IID_IUnknown) || guid_eq(riid, &LOCAL_IID_IThumbnailProvider)) {
        *ppv = &self->thumb;
    } else if (guid_eq(riid, &LOCAL_IID_IInitializeWithItem)) {
        *ppv = &self->initItem;
    } else if (guid_eq(riid, &LOCAL_IID_IInitializeWithFile)) {
        *ppv = &self->initFile;
    } else {
        return E_NOINTERFACE;
    }
    InterlockedIncrement(&self->refs);
    return S_OK;
}

static ULONG obj_addref(DittoThumbObj *self) {
    return (ULONG)InterlockedIncrement(&self->refs);
}

static ULONG obj_release(DittoThumbObj *self) {
    ULONG r = (ULONG)InterlockedDecrement(&self->refs);
    if (r == 0) {
        if (self->filePath) free(self->filePath);
        free(self);
        InterlockedDecrement(&g_dllRefs);
    }
    return r;
}

static HRESULT STDMETHODCALLTYPE thumb_qi(IThumbnailProvider *This, REFIID riid, void **ppv) { return obj_qi(from_thumb(This), riid, ppv); }
static ULONG STDMETHODCALLTYPE thumb_addref(IThumbnailProvider *This) { return obj_addref(from_thumb(This)); }
static ULONG STDMETHODCALLTYPE thumb_release(IThumbnailProvider *This) { return obj_release(from_thumb(This)); }

static HRESULT STDMETHODCALLTYPE thumb_get(IThumbnailProvider *This, UINT cx, HBITMAP *phbmp, WTS_ALPHATYPE *pdwAlpha) {
    DittoThumbObj *self = from_thumb(This);
    if (!phbmp || !pdwAlpha) return E_POINTER;
    *phbmp = NULL;
    *pdwAlpha = WTSAT_UNKNOWN;
    if (!self->filePath || self->filePath[0] == L'\0') return E_UNEXPECTED;

    HANDLE hFile = CreateFileW(self->filePath, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (hFile == INVALID_HANDLE_VALUE) return E_FAIL;

    /* Tier 1a: embedded uncompressed ZIP thumbnail.png */
    uint32_t zipPngLen = 0;
    uint8_t *zipPng = extract_zip_stored_thumbnail(hFile, &zipPngLen);
    if (zipPng) {
        CloseHandle(hFile);
        HRESULT hr = decode_png_memory(zipPng, zipPngLen, cx, phbmp, pdwAlpha);
        free(zipPng);
        return hr;
    }

    /* Tier 1b: per-user disk cache */
    wchar_t cacheDir[2048];
    wchar_t cacheFile[2048];
    int hasCachePath = build_cache_paths(self->filePath, hFile, cacheDir, 2048, cacheFile, 2048);
    CloseHandle(hFile);
    if (!hasCachePath) return E_FAIL;

    if (GetFileAttributesW(cacheFile) != INVALID_FILE_ATTRIBUTES) {
        HRESULT hr = decode_png_file(cacheFile, cx, phbmp, pdwAlpha);
        if (SUCCEEDED(hr)) return hr;
    }

    /* Tier 2: invoke registered app thumbnail command on cache miss */
    if (run_registered_thumbnailer(self->filePath, cacheDir, cacheFile, cx)) {
        return decode_png_file(cacheFile, cx, phbmp, pdwAlpha);
    }

    return E_FAIL;
}

static HRESULT STDMETHODCALLTYPE item_qi(IInitializeWithItem *This, REFIID riid, void **ppv) { return obj_qi(from_item(This), riid, ppv); }
static ULONG STDMETHODCALLTYPE item_addref(IInitializeWithItem *This) { return obj_addref(from_item(This)); }
static ULONG STDMETHODCALLTYPE item_release(IInitializeWithItem *This) { return obj_release(from_item(This)); }

static HRESULT STDMETHODCALLTYPE item_init(IInitializeWithItem *This, IShellItem *psi, DWORD grfMode) {
    (void)grfMode;
    DittoThumbObj *self = from_item(This);
    if (!psi) return E_INVALIDARG;
    PWSTR path = NULL;
    HRESULT hr = IShellItem_GetDisplayName(psi, SIGDN_FILESYSPATH, &path);
    if (FAILED(hr) || !path) return E_FAIL;
    size_t len = wcslen(path);
    wchar_t *copy = (wchar_t *)malloc((len + 1) * sizeof(wchar_t));
    if (!copy) {
        CoTaskMemFree(path);
        return E_OUTOFMEMORY;
    }
    memcpy(copy, path, (len + 1) * sizeof(wchar_t));
    CoTaskMemFree(path);
    if (self->filePath) free(self->filePath);
    self->filePath = copy;
    return S_OK;
}

static HRESULT STDMETHODCALLTYPE file_qi(IInitializeWithFile *This, REFIID riid, void **ppv) { return obj_qi(from_file(This), riid, ppv); }
static ULONG STDMETHODCALLTYPE file_addref(IInitializeWithFile *This) { return obj_addref(from_file(This)); }
static ULONG STDMETHODCALLTYPE file_release(IInitializeWithFile *This) { return obj_release(from_file(This)); }

static HRESULT STDMETHODCALLTYPE file_init(IInitializeWithFile *This, LPCWSTR pszFilePath, DWORD grfMode) {
    (void)grfMode;
    DittoThumbObj *self = from_file(This);
    if (!pszFilePath || pszFilePath[0] == L'\0') return E_INVALIDARG;
    size_t len = wcslen(pszFilePath);
    wchar_t *copy = (wchar_t *)malloc((len + 1) * sizeof(wchar_t));
    if (!copy) return E_OUTOFMEMORY;
    memcpy(copy, pszFilePath, (len + 1) * sizeof(wchar_t));
    if (self->filePath) free(self->filePath);
    self->filePath = copy;
    return S_OK;
}

static IThumbnailProviderVtbl g_thumbVtbl = { thumb_qi, thumb_addref, thumb_release, thumb_get };
static IInitializeWithItemVtbl g_itemVtbl = { item_qi, item_addref, item_release, item_init };
static IInitializeWithFileVtbl g_fileVtbl = { file_qi, file_addref, file_release, file_init };

/* Class Factory */
typedef struct DittoClassFactory {
    IClassFactory factory;
    volatile LONG refs;
} DittoClassFactory;

static HRESULT STDMETHODCALLTYPE cf_qi(IClassFactory *This, REFIID riid, void **ppv) {
    if (!ppv) return E_POINTER;
    *ppv = NULL;
    if (guid_eq(riid, &LOCAL_IID_IUnknown) || guid_eq(riid, &LOCAL_IID_IClassFactory)) {
        *ppv = This;
        InterlockedIncrement(&((DittoClassFactory *)This)->refs);
        return S_OK;
    }
    return E_NOINTERFACE;
}

static ULONG STDMETHODCALLTYPE cf_addref(IClassFactory *This) {
    return (ULONG)InterlockedIncrement(&((DittoClassFactory *)This)->refs);
}

static ULONG STDMETHODCALLTYPE cf_release(IClassFactory *This) {
    DittoClassFactory *self = (DittoClassFactory *)This;
    ULONG r = (ULONG)InterlockedDecrement(&self->refs);
    if (r == 0) {
        free(self);
        InterlockedDecrement(&g_dllRefs);
    }
    return r;
}

static HRESULT STDMETHODCALLTYPE cf_create(IClassFactory *This, IUnknown *pUnkOuter, REFIID riid, void **ppv) {
    (void)This;
    if (!ppv) return E_POINTER;
    *ppv = NULL;
    if (pUnkOuter != NULL) return CLASS_E_NOAGGREGATION;

    DittoThumbObj *obj = (DittoThumbObj *)calloc(1, sizeof(DittoThumbObj));
    if (!obj) return E_OUTOFMEMORY;
    obj->thumb.lpVtbl = &g_thumbVtbl;
    obj->initItem.lpVtbl = &g_itemVtbl;
    obj->initFile.lpVtbl = &g_fileVtbl;
    obj->refs = 1;
    InterlockedIncrement(&g_dllRefs);

    HRESULT hr = obj_qi(obj, riid, ppv);
    obj_release(obj);
    return hr;
}

static HRESULT STDMETHODCALLTYPE cf_lock(IClassFactory *This, BOOL fLock) {
    (void)This;
    if (fLock) InterlockedIncrement(&g_dllRefs);
    else InterlockedDecrement(&g_dllRefs);
    return S_OK;
}

static IClassFactoryVtbl g_cfVtbl = { cf_qi, cf_addref, cf_release, cf_create, cf_lock };

STDAPI DllGetClassObject(REFCLSID rclsid, REFIID riid, LPVOID *ppv) {
    if (!ppv) return E_POINTER;
    *ppv = NULL;
    if (!guid_eq(rclsid, &CLSID_DittoThumb)) return CLASS_E_CLASSNOTAVAILABLE;

    DittoClassFactory *cf = (DittoClassFactory *)calloc(1, sizeof(DittoClassFactory));
    if (!cf) return E_OUTOFMEMORY;
    cf->factory.lpVtbl = &g_cfVtbl;
    cf->refs = 1;
    InterlockedIncrement(&g_dllRefs);

    HRESULT hr = cf_qi(&cf->factory, riid, ppv);
    cf_release(&cf->factory);
    return hr;
}

STDAPI DllCanUnloadNow(void) {
    return g_dllRefs == 0 ? S_OK : S_FALSE;
}

BOOL WINAPI DllMain(HINSTANCE hinst, DWORD reason, LPVOID reserved) {
    (void)reserved;
    if (reason == DLL_PROCESS_ATTACH) DisableThreadLibraryCalls(hinst);
    return g_version[0] != 0; /* Read here so the linker keeps it. */
}

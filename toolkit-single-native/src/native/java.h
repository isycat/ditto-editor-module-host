// The app's Java, run inside this program's own process (single.c): what the app directory's jpackage launcher does, from
// the same .cfg, so the app's windows belong to the program people start and pin, which Windows' taskbar knows them by.
// A window's taskbar button is its process's program's (where the app claims no id of its own): pinned by dragging
// ditto-ide.exe, the pin is the single file's, and the window, run by the same file, goes on it.
//
// As jpackage's launcher (src/jdk.jpackage, applauncher: WinLauncher.cpp, AppLauncher.cpp, JvmLauncher.cpp, CfgFile.cpp,
// StringProcessing.cpp, JDK 25): the launcher's <name>.cfg in the directory's app directory; its values with $APPDIR,
// $BINDIR, $ROOTDIR and set environment variables expanded ("\$" a dollar, "\\" a backslash); the app directory added to
// PATH; the runtime's bin directory searched for the libraries Java loads by name; and JLI_Launch called with
//   <launcher> [--module-path <app.modulepath>...] [-classpath <app.classpath;...>] [-splash:<app.splash>]
//   <java-options...> -Djpackage.app-path=<launcher> [-m <app.mainmodule>] [<app.mainclass>] [-jar <app.mainjar>]
//   <this program's arguments, or the .cfg's [ArgOptions] arguments where it was given none>
// in the system's code page, as jpackage passes them. -Djpackage.app-path names the directory's launcher, as it does when
// that launcher runs: the app finds its directory and its id from it.

typedef int (*JliLaunch)(int argc, char **argv, int jargc, const char **jargv, int appclassc, const char **appclassv,
    const char *fullversion, const char *dotversion, const char *pname, const char *lname,
    unsigned char javaargs, unsigned char cpwildcard, unsigned char javaw, int ergo);

typedef LPWSTR *(WINAPI *SplitCommandLine)(LPCWSTR line, int *count);

/** A growing list of strings, each its own allocation. */
typedef struct {
    wchar_t **items;
    int count, room;
} Words;

static void addWord(Words *words, wchar_t *word) {
    if (words->count == words->room) {
        int room = words->room == 0 ? 64 : words->room * 2;
        wchar_t **items = (wchar_t **)allocate((size_t)room * sizeof(wchar_t *));
        if (words->count > 0) memcpy(items, words->items, (size_t)words->count * sizeof(wchar_t *));
        if (words->items != NULL) HeapFree(GetProcessHeap(), 0, words->items);
        words->items = items;
        words->room = room;
    }
    words->items[words->count++] = word;
}

/** A copy of [n] characters of [text]. */
static wchar_t *copyOf(const wchar_t *text, size_t n) {
    wchar_t *out = (wchar_t *)allocate((n + 1) * sizeof(wchar_t));
    memcpy(out, text, n * sizeof(wchar_t));
    out[n] = 0;
    return out;
}

/** [a] followed by [b], new. */
static wchar_t *joined(const wchar_t *a, const wchar_t *b) {
    size_t n = wcslen(a), m = wcslen(b);
    wchar_t *out = (wchar_t *)allocate((n + m + 1) * sizeof(wchar_t));
    memcpy(out, a, n * sizeof(wchar_t));
    memcpy(out + n, b, (m + 1) * sizeof(wchar_t));
    return out;
}

/** [words] joined with [between], new. */
static wchar_t *joinedWith(const Words *words, wchar_t between) {
    size_t n = 1;
    for (int i = 0; i < words->count; i++) n += wcslen(words->items[i]) + 1;
    wchar_t *out = (wchar_t *)allocate(n * sizeof(wchar_t)), *at = out;
    for (int i = 0; i < words->count; i++) {
        if (i > 0) *at++ = between;
        size_t m = wcslen(words->items[i]);
        memcpy(at, words->items[i], m * sizeof(wchar_t));
        at += m;
    }
    *at = 0;
    return out;
}

/** The value of the .cfg macro or environment variable [name] ([n] characters), or NULL where it is neither: a variable's a new string, never freed, as the few read live as long as this program. */
static const wchar_t *macroValue(const wchar_t *name, size_t n, const wchar_t *appDir, const wchar_t *binDir, const wchar_t *rootDir) {
    if (n == 6 && wcsncmp(name, L"APPDIR", 6) == 0) return appDir;
    if (n == 6 && wcsncmp(name, L"BINDIR", 6) == 0) return binDir;
    if (n == 7 && wcsncmp(name, L"ROOTDIR", 7) == 0) return rootDir;
    wchar_t *variable = copyOf(name, n);
    DWORD size = GetEnvironmentVariableW(variable, NULL, 0);
    wchar_t *value = NULL;
    if (size > 0) {
        value = (wchar_t *)allocate((size_t)size * sizeof(wchar_t));
        if (GetEnvironmentVariableW(variable, value, size) != size - 1) value = NULL;
    }
    HeapFree(GetProcessHeap(), 0, variable);
    return value;
}

static int variableFirst(wchar_t c) { return (c >= L'A' && c <= L'Z') || (c >= L'a' && c <= L'z') || c == L'_'; }

static int variableOther(wchar_t c) { return variableFirst(c) || (c >= L'0' && c <= L'9'); }

/**
 * [value] with its macros expanded, as jpackage's StringProcessing does: a variable neither macro nor set stays as
 * written. Written into [out] where it is not NULL; the characters it takes, without the closing 0, either way, so one
 * pass measures and the next writes, and the two never differ.
 */
static size_t expandInto(const wchar_t *value, wchar_t *out, const wchar_t *appDir, const wchar_t *binDir, const wchar_t *rootDir) {
    size_t at = 0;
    const wchar_t *c = value;
    while (*c) {
        if (*c == L'\\' && (c[1] == L'\\' || c[1] == L'$')) {
            if (out != NULL) out[at] = c[1];
            at++;
            c += 2;
            continue;
        }
        if (*c == L'$' && c[1]) {
            const wchar_t *name = c + 1, *end = NULL, *known = NULL;
            if (*name == L'{') {
                end = wcschr(name, L'}');
                if (end != NULL) {
                    known = macroValue(name + 1, (size_t)(end - name - 1), appDir, binDir, rootDir);
                    end++;
                }
            } else if (variableFirst(*name)) {
                end = name;
                while (variableOther(*end)) end++;
                known = macroValue(name, (size_t)(end - name), appDir, binDir, rootDir);
            }
            if (end != NULL) {
                const wchar_t *from = known != NULL ? known : c;
                size_t n = known != NULL ? wcslen(known) : (size_t)(end - c);
                if (out != NULL) memcpy(out + at, from, n * sizeof(wchar_t));
                at += n;
                c = end;
                continue;
            }
        }
        if (out != NULL) out[at] = *c;
        at++;
        c++;
    }
    return at;
}

/** [value] with its macros expanded ([expandInto]), new. */
static wchar_t *expanded(const wchar_t *value, const wchar_t *appDir, const wchar_t *binDir, const wchar_t *rootDir) {
    size_t n = expandInto(value, NULL, appDir, binDir, rootDir);
    wchar_t *out = (wchar_t *)allocate((n + 1) * sizeof(wchar_t));
    expandInto(value, out, appDir, binDir, rootDir);
    out[n] = 0;
    return out;
}

/** The .cfg's values this program reads; a single value is the last one given, as jpackage takes it. */
typedef struct {
    Words classpath, modulepath, javaOptions, arguments;
    wchar_t *mainclass, *mainmodule, *mainjar, *splash, *runtime;
} Cfg;

/** Reads the launcher's .cfg at [path], its values expanded. */
static void readCfg(const wchar_t *path, Cfg *cfg, const wchar_t *appDir, const wchar_t *binDir, const wchar_t *rootDir) {
    HANDLE file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) fail(L"The launcher could not read this app's settings (its launcher's .cfg).");
    LARGE_INTEGER size;
    if (!GetFileSizeEx(file, &size) || size.QuadPart > (1 << 24)) fail(L"This app's settings (its launcher's .cfg) are damaged.");
    char *bytes = (char *)allocate((size_t)size.QuadPart + 1);
    if (size.QuadPart > 0 && !readAt(file, 0, bytes, (DWORD)size.QuadPart)) fail(L"The launcher could not read this app's settings (its launcher's .cfg).");
    CloseHandle(file);
    int n = (int)size.QuadPart, from = 0;
    if (n >= 3 && (unsigned char)bytes[0] == 0xEF && (unsigned char)bytes[1] == 0xBB && (unsigned char)bytes[2] == 0xBF) from = 3;
    wchar_t *text = (wchar_t *)allocate(((size_t)n + 1) * sizeof(wchar_t));
    int length = n - from == 0 ? 0 : MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, bytes + from, n - from, text, n);
    if (n - from > 0 && length <= 0) fail(L"This app's settings (its launcher's .cfg) are not UTF-8.");
    text[length] = 0;
    HeapFree(GetProcessHeap(), 0, bytes);
    enum { NONE, APPLICATION, JAVA_OPTIONS, ARG_OPTIONS } section = NONE;
    wchar_t *line = text;
    while (*line) {
        wchar_t *end = wcschr(line, L'\n');
        wchar_t *next = end != NULL ? end + 1 : line + wcslen(line);
        if (end == NULL) end = next;
        if (end > line && end[-1] == L'\r') end--;
        *end = 0;
        if (*line == 0 || *line == L';') {
            line = next;
            continue;
        }
        if (*line == L'[') {
            wchar_t *close = wcsrchr(line, L']');
            if (close == NULL) fail(L"This app's settings (its launcher's .cfg) are damaged: a section has no ']'.");
            *close = 0;
            section = wcscmp(line + 1, L"Application") == 0 ? APPLICATION : wcscmp(line + 1, L"JavaOptions") == 0 ? JAVA_OPTIONS
                : wcscmp(line + 1, L"ArgOptions") == 0 ? ARG_OPTIONS : NONE;
            line = next;
            continue;
        }
        // The name ends at the first '=' no backslash comes before.
        wchar_t *equals = line;
        while ((equals = wcschr(equals, L'=')) != NULL && equals > line && equals[-1] == L'\\') equals++;
        const wchar_t *value = L"";
        if (equals != NULL) {
            *equals = 0;
            value = equals + 1;
        }
        wchar_t *v = expanded(value, appDir, binDir, rootDir);
        if (section == APPLICATION) {
            if (wcscmp(line, L"app.classpath") == 0) addWord(&cfg->classpath, v);
            else if (wcscmp(line, L"app.modulepath") == 0) addWord(&cfg->modulepath, v);
            else if (wcscmp(line, L"app.mainclass") == 0) cfg->mainclass = v;
            else if (wcscmp(line, L"app.mainmodule") == 0) cfg->mainmodule = v;
            else if (wcscmp(line, L"app.mainjar") == 0) cfg->mainjar = v;
            else if (wcscmp(line, L"app.splash") == 0) cfg->splash = v;
            else if (wcscmp(line, L"app.runtime") == 0) cfg->runtime = v;
        } else if (section == JAVA_OPTIONS && wcscmp(line, L"java-options") == 0) {
            addWord(&cfg->javaOptions, v);
        } else if (section == ARG_OPTIONS && wcscmp(line, L"arguments") == 0) {
            addWord(&cfg->arguments, v);
        }
        line = next;
    }
}

/** [path] without its last name, new. */
static wchar_t *directoryOf(const wchar_t *path) {
    const wchar_t *slash = wcsrchr(path, L'\\');
    if (slash == NULL) fail(L"The launcher could not tell which directory this app's launcher is in.");
    return copyOf(path, (size_t)(slash - path));
}

/** [text] in the system's code page, as jpackage passes Java its arguments. */
static char *inCodePage(const wchar_t *text) {
    int n = WideCharToMultiByte(CP_ACP, 0, text, -1, NULL, 0, NULL, NULL);
    if (n <= 0) fail(L"The launcher could not pass this app an argument.");
    char *out = (char *)allocate((size_t)n);
    WideCharToMultiByte(CP_ACP, 0, text, -1, out, n, NULL, NULL);
    return out;
}

/**
 * Runs the app's Java in this process for the app directory's launcher [launcher] (a plain path), with this program's
 * arguments, and returns its exit code.
 */
static int runJava(const wchar_t *launcher) {
    wchar_t *rootDir = directoryOf(launcher);
    wchar_t *appDir = joined(rootDir, L"\\app");
    const wchar_t *base = wcsrchr(launcher, L'\\') + 1;
    const wchar_t *dot = wcsrchr(base, L'.');
    wchar_t *cfgName = copyOf(base, dot != NULL && _wcsicmp(dot, L".exe") == 0 ? (size_t)(dot - base) : wcslen(base));
    wchar_t *cfgPath = joined(joined(joined(appDir, L"\\"), cfgName), L".cfg");
    Cfg cfg = {0};
    readCfg(cfgPath, &cfg, appDir, rootDir, rootDir);

    // The app directory on PATH, for the libraries the app loads by name (jpackage restarts its launcher to have it so).
    {
        DWORD size = GetEnvironmentVariableW(L"PATH", NULL, 0);
        wchar_t *path = (wchar_t *)allocate(((size_t)size + 1) * sizeof(wchar_t));
        if (size == 0 || GetEnvironmentVariableW(L"PATH", path, size) != size - 1) path[0] = 0;
        int contains = 0;
        size_t appLength = wcslen(appDir);
        for (wchar_t *each = path; *each;) {
            wchar_t *end = wcschr(each, L';');
            size_t n = end != NULL ? (size_t)(end - each) : wcslen(each);
            if (n == appLength && _wcsnicmp(each, appDir, n) == 0) contains = 1;
            if (end == NULL) break;
            each = end + 1;
        }
        if (!contains) SetEnvironmentVariableW(L"PATH", joined(joined(path, L";"), appDir));
    }

    // The runtime's libraries: jli.dll, then what Java loads by name (zip.dll and others) from the runtime's bin.
    wchar_t *runtime = cfg.runtime != NULL ? cfg.runtime : joined(rootDir, L"\\runtime");
    wchar_t *bin = joined(runtime, L"\\bin");
    wchar_t *jli = joined(bin, L"\\jli.dll");
    SetDllDirectoryW(bin);
    AddDllDirectory(bin);
    HMODULE library = LoadLibraryExW(jli, NULL, LOAD_LIBRARY_SEARCH_DEFAULT_DIRS);
    if (library == NULL) fail(L"The launcher could not load this app's Java (its runtime's jli.dll).");
    JliLaunch launch = (JliLaunch)(void *)GetProcAddress(library, "JLI_Launch");
    if (launch == NULL) fail(L"This app's Java has no JLI_Launch.");

    Words args = {0};
    addWord(&args, (wchar_t *)launcher);
    for (int i = 0; i < cfg.modulepath.count; i++) {
        addWord(&args, L"--module-path");
        addWord(&args, cfg.modulepath.items[i]);
    }
    if (cfg.classpath.count > 0) {
        addWord(&args, L"-classpath");
        addWord(&args, joinedWith(&cfg.classpath, L';'));
    }
    if (cfg.splash != NULL && GetFileAttributesW(cfg.splash) != INVALID_FILE_ATTRIBUTES) addWord(&args, joined(L"-splash:", cfg.splash));
    for (int i = 0; i < cfg.javaOptions.count; i++) addWord(&args, cfg.javaOptions.items[i]);
    // Its own report of a crash and its heap dump beside the run's record, wherever the launcher keeps that: the last
    // one given counts.
    {
        wchar_t *record = (wchar_t *)allocate(PATH_MAX_W * sizeof(wchar_t));
        DWORD n = GetEnvironmentVariableW(L"TOOLKIT_LAUNCH_RECORD", record, PATH_MAX_W);
        if (n > 0 && n < PATH_MAX_W && wcsrchr(record, L'\\') != NULL) {
            wchar_t *records = directoryOf(record);
            addWord(&args, joined(joined(L"-XX:ErrorFile=", records), L"\\hs_err_pid%p.log"));
            addWord(&args, joined(L"-XX:HeapDumpPath=", records));
        }
    }
    addWord(&args, joined(L"-Djpackage.app-path=", launcher));
    if (cfg.mainmodule != NULL) {
        addWord(&args, L"-m");
        addWord(&args, cfg.mainmodule);
    }
    if (cfg.mainclass != NULL) addWord(&args, cfg.mainclass);
    if (cfg.mainjar != NULL) {
        addWord(&args, L"-jar");
        addWord(&args, cfg.mainjar);
    }
    // This program's arguments, split as Windows' shell splits a command line; the .cfg's where it was given none.
    HMODULE shell = LoadLibraryExW(L"shell32.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    SplitCommandLine split = shell != NULL ? (SplitCommandLine)(void *)GetProcAddress(shell, "CommandLineToArgvW") : NULL;
    if (split == NULL) fail(L"The launcher could not read its command line.");
    int count = 0;
    LPWSTR *given = split(GetCommandLineW(), &count);
    if (given == NULL) fail(L"The launcher could not read its command line.");
    if (count > 1) {
        for (int i = 1; i < count; i++) addWord(&args, given[i]);
    } else {
        for (int i = 0; i < cfg.arguments.count; i++) addWord(&args, cfg.arguments.items[i]);
    }

    char **argv = (char **)allocate(((size_t)args.count + 1) * sizeof(char *));
    for (int i = 0; i < args.count; i++) argv[i] = inCodePage(args.items[i]);
    argv[args.count] = NULL;
    return launch(args.count, argv, 0, NULL, 0, NULL, "", "", "java", "java", 0, 0, 0, 0);
}

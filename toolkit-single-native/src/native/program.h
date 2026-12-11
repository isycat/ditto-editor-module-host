// A native program's code, run inside this program's own process (single.c), as java.h runs a JVM app's: so the
// program's windows belong to the program people start and pin, which Windows' taskbar knows them by. Its app
// directory's launcher is then the program as a library (`<name>.dll`, Kotlin/Native's shared library), with what it
// loads beside it (Skia's DLL); the library exports
//   int toolkit_program_main(int argc, char **argv)
// which runs the program with its arguments (UTF-8, without the program's own name) and returns its exit code.

typedef int (*ProgramMain)(int argc, char **argv);

/** Whether [launcher] (a path) is a native program's library rather than a JVM app's launcher. */
static int isProgramLibrary(const wchar_t *launcher) {
    const wchar_t *dot = wcsrchr(launcher, L'.');
    return dot != NULL && _wcsicmp(dot, L".dll") == 0;
}

/** [text] in UTF-8, a new allocation. */
static char *utf8Of(const wchar_t *text) {
    int n = WideCharToMultiByte(CP_UTF8, 0, text, -1, NULL, 0, NULL, NULL);
    char *out = (char *)allocate((size_t)(n > 0 ? n : 1));
    if (n > 0) WideCharToMultiByte(CP_UTF8, 0, text, -1, out, n, NULL, NULL);
    else out[0] = 0;
    return out;
}

/**
 * Runs the native program whose library is [library] (a plain path) in this process, with this program's arguments,
 * and returns its exit code. The libraries it loads are found beside it first.
 */
static int runProgram(const wchar_t *library) {
    HMODULE program = LoadLibraryExW(library, NULL, LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_DEFAULT_DIRS);
    if (program == NULL) fail(L"The launcher could not load this app's program.");
    ProgramMain run = (ProgramMain)(void *)GetProcAddress(program, "toolkit_program_main");
    if (run == NULL) fail(L"This app's program has no toolkit_program_main.");
    // This program's arguments, split as Windows' shell splits a command line, less its own name.
    HMODULE shell = LoadLibraryExW(L"shell32.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    SplitCommandLine split = shell != NULL ? (SplitCommandLine)(void *)GetProcAddress(shell, "CommandLineToArgvW") : NULL;
    if (split == NULL) fail(L"The launcher could not read its command line.");
    int count = 0;
    LPWSTR *given = split(GetCommandLineW(), &count);
    if (given == NULL) fail(L"The launcher could not read its command line.");
    int argc = count > 0 ? count - 1 : 0;
    char **argv = (char **)allocate(((size_t)argc + 1) * sizeof(char *));
    for (int i = 0; i < argc; i++) argv[i] = utf8Of(given[i + 1]);
    argv[argc] = NULL;
    LocalFree(given);
    return run(argc, argv);
}

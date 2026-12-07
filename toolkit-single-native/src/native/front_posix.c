// The launcher for a Linux app directory jpackage made: bin/<name> is this program. It starts the app's JVM itself,
// through the runtime's launcher library (lib/runtime/lib/libjli.so, as `java` does), from the app's settings
// (lib/app/<name>.cfg, jpackage's format), in this process, with its arguments, standard streams and working directory.
// jpackage's own launcher is not used: it asks dpkg and rpm at every start whether a package installed it (some
// 360 ms), which a toolkit app never needs. Before Java starts it gives the app a character set that writes every
// file name (see utf8_posix.h), which Java fixes as it starts.
//
// The settings read are those jpackage writes: in [Application], app.classpath, app.mainjar, app.mainclass,
// app.modulepath and app.mainmodule; java-options in [JavaOptions]; arguments in [ArgOptions], given where the person
// gives none. $APPDIR (lib/app), $BINDIR (bin) and $ROOTDIR (the directory) are replaced in each, and ${NAME} by the
// environment variable NAME, as jpackage's launcher does (a game's class cache is under ${HOME}); one not set is left as
// written, as there. Any other setting is
// refused, so one this program does not know is never passed over in silence.

#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "utf8_posix.h"

typedef int (*Launch)(int argc, char **argv, int jargc, const char **jargv, int appclassc, const char **appclassv,
                      const char *fullversion, const char *dotversion, const char *pname, const char *lname,
                      unsigned char javaargs, unsigned char cpwildcard, unsigned char javaw, int ergo);

static void fail(const char *what, const char *detail) {
    fprintf(stderr, "The launcher could not start this app: %s%s%s\n", what, detail ? ": " : "", detail ? detail : "");
    exit(127);
}

static void *grown(void *block, size_t size) {
    void *more = realloc(block, size);
    if (more == NULL) fail("it ran out of memory", NULL);
    return more;
}

/** A list of strings, grown as needed. */
typedef struct {
    char **items;
    int count, room;
} List;

static void add(List *list, char *item) {
    if (list->count + 1 >= list->room) {
        list->room = list->room ? list->room * 2 : 64;
        list->items = (char **)grown(list->items, (size_t)list->room * sizeof(char *));
    }
    list->items[list->count++] = item;
    list->items[list->count] = NULL;
}

/** [value] with $APPDIR, $BINDIR and $ROOTDIR replaced by [root]'s directories, and each set ${NAME} by its value. */
static char *expand(const char *value, const char *root) {
    size_t room = strlen(value) + 1, used = 0;
    char *out = (char *)grown(NULL, room);
    for (const char *at = value; *at;) {
        const char *with = NULL, *suffix = "";
        size_t skip = 0;
        if (strncmp(at, "$APPDIR", 7) == 0) with = root, suffix = "/lib/app", skip = 7;
        else if (strncmp(at, "$BINDIR", 7) == 0) with = root, suffix = "/bin", skip = 7;
        else if (strncmp(at, "$ROOTDIR", 8) == 0) with = root, skip = 8;
        else if (at[0] == '$' && at[1] == '{') {
            const char *end = strchr(at + 2, '}');
            if (end != NULL && end > at + 2) {
                char name[256];
                size_t length = (size_t)(end - at - 2);
                if (length < sizeof name) {
                    memcpy(name, at + 2, length);
                    name[length] = 0;
                    if ((with = getenv(name)) != NULL) skip = (size_t)(end - at) + 1;
                }
            }
        }
        size_t length = with ? strlen(with) + strlen(suffix) : 1;
        if (used + length + 1 > room) {
            room = (used + length + 1) * 2;
            out = (char *)grown(out, room);
        }
        if (with) {
            used += (size_t)sprintf(out + used, "%s%s", with, suffix);
            at += skip;
        } else {
            out[used++] = *at++;
        }
    }
    out[used] = 0;
    return out;
}

/** [parts] joined with ':', or NULL where there are none. */
static char *joined(const List *parts) {
    if (parts->count == 0) return NULL;
    size_t length = 1;
    for (int i = 0; i < parts->count; i++) length += strlen(parts->items[i]) + 1;
    char *out = (char *)grown(NULL, length);
    out[0] = 0;
    for (int i = 0; i < parts->count; i++) {
        if (i) strcat(out, ":");
        strcat(out, parts->items[i]);
    }
    return out;
}

int main(int argc, char **argv) {
    char self[PATH_MAX];
    ssize_t length = readlink("/proc/self/exe", self, sizeof(self) - 1);
    if (length <= 0) fail("it could not find where it runs from", NULL);
    self[length] = 0;
    // <root>/bin/<name>
    char root[PATH_MAX];
    strcpy(root, self);
    char *name = strrchr(root, '/');
    if (name == NULL) fail("it could not find where it runs from", self);
    *name++ = 0;
    char *bin = strrchr(root, '/');
    if (bin == NULL) fail("it could not find where it runs from", self);
    *bin = 0;

    char path[PATH_MAX + 64];
    snprintf(path, sizeof(path), "%s/lib/app/%s.cfg", root, name);
    FILE *settings = fopen(path, "r");
    if (settings == NULL) fail("its settings could not be read", path);
    List options = {0}, classpath = {0}, modulepath = {0}, arguments = {0};
    char *mainClass = NULL, *mainJar = NULL, *mainModule = NULL;
    char section[64] = "";
    char *line = NULL;
    size_t lineRoom = 0;
    ssize_t read;
    while ((read = getline(&line, &lineRoom, settings)) >= 0) {
        while (read > 0 && (line[read - 1] == '\n' || line[read - 1] == '\r')) line[--read] = 0;
        if (read == 0 || line[0] == '#' || line[0] == ';') continue;
        if (line[0] == '[') {
            snprintf(section, sizeof(section), "%s", line);
            continue;
        }
        char *equals = strchr(line, '=');
        if (equals == NULL) fail("a line of its settings is not a setting", line);
        *equals = 0;
        char *key = line, *value = expand(equals + 1, root);
        if (strcmp(section, "[JavaOptions]") == 0 && strcmp(key, "java-options") == 0) add(&options, value);
        else if (strcmp(section, "[ArgOptions]") == 0 && strcmp(key, "arguments") == 0) add(&arguments, value);
        else if (strcmp(section, "[Application]") == 0 && strcmp(key, "app.classpath") == 0) add(&classpath, value);
        else if (strcmp(section, "[Application]") == 0 && strcmp(key, "app.modulepath") == 0) add(&modulepath, value);
        else if (strcmp(section, "[Application]") == 0 && strcmp(key, "app.mainclass") == 0) mainClass = value;
        else if (strcmp(section, "[Application]") == 0 && strcmp(key, "app.mainjar") == 0) mainJar = value;
        else if (strcmp(section, "[Application]") == 0 && strcmp(key, "app.mainmodule") == 0) mainModule = value;
        else fail("its settings have one this launcher does not know", key);
    }
    free(line);
    fclose(settings);
    if (mainClass == NULL && mainJar == NULL && mainModule == NULL) fail("its settings name no main class", path);

    // What `java` is given: the options, the program it is started by, then where its classes are and its main class.
    List java = {0};
    add(&java, argv[0]);
    for (int i = 0; i < options.count; i++) add(&java, options.items[i]);
    char *appPath = (char *)grown(NULL, strlen(self) + 32);
    sprintf(appPath, "-Djpackage.app-path=%s", self);
    add(&java, appPath);
    char *modules = joined(&modulepath);
    if (modules) {
        add(&java, "--module-path");
        add(&java, modules);
    }
    if (mainJar && mainClass) {
        List all = {0};
        add(&all, mainJar);
        for (int i = 0; i < classpath.count; i++) add(&all, classpath.items[i]);
        classpath = all;
    }
    char *classes = joined(&classpath);
    if (classes) {
        add(&java, "-classpath");
        add(&java, classes);
    }
    if (mainModule) {
        add(&java, "-m");
        add(&java, mainModule);
    } else if (mainClass) {
        add(&java, mainClass);
    } else {
        add(&java, "-jar");
        add(&java, mainJar);
    }
    if (argc > 1) {
        for (int i = 1; i < argc; i++) add(&java, argv[i]);
    } else {
        for (int i = 0; i < arguments.count; i++) add(&java, arguments.items[i]);
    }

    snprintf(path, sizeof(path), "%s/lib/runtime/lib/libjli.so", root);
    void *jli = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (jli == NULL) fail("its Java runtime could not be loaded", dlerror());
    Launch launch = (Launch)dlsym(jli, "JLI_Launch");
    if (launch == NULL) fail("its Java runtime has no launcher", path);
    utf8FileNames();
    return launch(java.count, java.items, 0, NULL, 0, NULL, "", "", "java", "java", 0, 0, 0, 0);
}

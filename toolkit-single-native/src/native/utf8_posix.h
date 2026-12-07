// What the Linux launchers (single_posix.c, front_posix.c) do before they start Java.
#ifndef TOOLKIT_UTF8_POSIX_H
#define TOOLKIT_UTF8_POSIX_H

#include <langinfo.h>
#include <locale.h>
#include <stdlib.h>
#include <strings.h>

/**
 * Gives the app a character set that writes every file name: Java reads and writes file names, and the arguments it is
 * given, in the locale's character set, fixed as it starts, so under one that is not UTF-8 (the C or POSIX locale of a
 * container or a bare session, or a legacy one) a name outside it cannot even be named, and a project or home directory
 * with one cannot be opened. Where the locale's is not UTF-8 the app runs with C.UTF-8's characters, its language and
 * the rest of the locale as they were: what LC_ALL named moves to LANG, below the LC_CTYPE set here.
 */
static void utf8FileNames(void) {
    if (setlocale(LC_CTYPE, "") != NULL) {
        const char *set = nl_langinfo(CODESET);
        if (set != NULL && (strcasecmp(set, "UTF-8") == 0 || strcasecmp(set, "utf8") == 0)) return;
    }
    const char *all = getenv("LC_ALL");
    if (all != NULL && *all != 0) {
        setenv("LANG", all, 1);
        unsetenv("LC_ALL");
    }
    setenv("LC_CTYPE", "C.UTF-8", 1);
}

#endif

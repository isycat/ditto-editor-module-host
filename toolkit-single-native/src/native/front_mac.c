// The front launcher for a macOS app bundle: Contents/MacOS/<name>, the bundle's own program, is this one, and
// jpackage's launcher is there twice beside it, as <name>-splash and <name>-plain, each with its own settings
// (Contents/app/<name>-splash.cfg, <name>-plain.cfg). The splash one's has Java show the app's opening card the moment it
// starts, before Java is up (-splash:$APPDIR/splash.png, the card as the app's own first shows it), which the app's card
// then takes the place of (toolkit.shell.LauncherSplash). A run with one of the options in Contents/app/splash-quiet.txt
// (one a line: the options with which the app shows no card, and the one that runs it off the screen) starts the plain
// one, so it shows nothing.
//
// This program becomes the launcher it chooses (execv), keeping its process, arguments, standard streams and working
// directory: the process macOS started for the bundle stays the app's, so the Dock, the files Finder asks it to open and
// the bundle's identity are the app's own as before.

#include <errno.h>
#include <limits.h>
#include <mach-o/dyld.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

/** Whether [option] is a line of [file]; none where it cannot be read. */
static int listed(const char *file, const char *option) {
    FILE *list = fopen(file, "r");
    if (list == NULL) return 0;
    char line[256];
    int found = 0;
    while (!found && fgets(line, sizeof(line), list) != NULL) {
        line[strcspn(line, "\r\n")] = 0;
        found = line[0] != 0 && strcmp(line, option) == 0;
    }
    fclose(list);
    return found;
}

int main(int argc, char **argv) {
    char found[PATH_MAX];
    uint32_t size = sizeof(found);
    char self[PATH_MAX];
    if (_NSGetExecutablePath(found, &size) != 0 || realpath(found, self) == NULL) {
        fprintf(stderr, "The launcher could not find where it runs from.\n");
        return 127;
    }
    // <bundle>/Contents/MacOS/<name>: the directory, and the name.
    char *name = strrchr(self, '/');
    if (name == NULL) return 127;
    *name++ = 0;
    char quiet[PATH_MAX];
    if (snprintf(quiet, sizeof(quiet), "%s/../app/splash-quiet.txt", self) >= (int)sizeof(quiet)) return 127;
    // A new version tried out by the one that runs (toolkit.appshell.update) shows no card.
    int plain = getenv("TOOLKIT_UPDATE_TRIAL") != NULL;
    for (int i = 1; i < argc && !plain; i++) plain = listed(quiet, argv[i]);
    char target[PATH_MAX];
    if (snprintf(target, sizeof(target), "%s/%s-%s", self, name, plain ? "plain" : "splash") >= (int)sizeof(target)) return 127;
    execv(target, argv);
    fprintf(stderr, "The launcher could not start %s: %s\n", target, strerror(errno));
    return 127;
}

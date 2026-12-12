// toolkit-keeper: ends a program's processes once the program has ended, however it ended (toolkit.shell.OwnProcesses
// on Linux and macOS, where no job object ends them for it).
//
//   toolkit-keeper <program's pid>
//
// The program starts it as it starts, with a pipe as its standard input. It leaves the program's session, so a signal
// to the program's terminal does not end it with the program, and it is no child the program ends as it exits. Until
// the program ends it follows the program's process tree every POLL_MS: each process whose parent is the program or one
// it keeps, by its id and when it started (so an id the system gives again is not taken for it). Its standard input
// says which of them are the person's (a line "apart <pid>": what the program started for the person, which outlives
// it), and what descends from those is theirs too. Once the program has ended (its end of the pipe closes, or it is
// gone), it ends every process it keeps that still runs and is not the person's, deepest first, then looks again for
// what those started meanwhile, and ends itself.
#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>
#ifdef __APPLE__
#include <libproc.h>
#include <sys/proc_info.h>
#endif

#define POLL_MS 250
#define ROUNDS 5
#define MAX_CHILDREN 4096

typedef struct {
    pid_t pid, parent;
    uint64_t started;
} Process;

typedef struct {
    Process *items;
    size_t count, capacity;
} List;

static void add(List *list, Process p) {
    if (list->count == list->capacity) {
        list->capacity = list->capacity == 0 ? 64 : list->capacity * 2;
        Process *grown = realloc(list->items, list->capacity * sizeof(Process));
        if (grown == NULL) exit(70);
        list->items = grown;
    }
    list->items[list->count++] = p;
}

static Process *find(List *list, pid_t pid) {
    for (size_t i = list->count; i-- > 0;) if (list->items[i].pid == pid) return &list->items[i];
    return NULL;
}

#ifdef __APPLE__
/** When [pid] started (microseconds), or 0 where it no longer runs. */
static uint64_t startOf(pid_t pid) {
    struct proc_bsdinfo info;
    if (proc_pidinfo(pid, PROC_PIDTBSDINFO, 0, &info, sizeof(info)) != (int)sizeof(info)) return 0;
    return (uint64_t)info.pbi_start_tvsec * 1000000u + (uint64_t)info.pbi_start_tvusec;
}

/** The processes [pid] started that still run, into [into]: how many. */
static int childrenOf(pid_t pid, pid_t *into, int capacity) {
    int bytes = proc_listchildpids(pid, into, capacity * (int)sizeof(pid_t));
    if (bytes <= 0) return 0;
    int count = bytes / (int)sizeof(pid_t);
    return count > capacity ? capacity : count;
}
#else
/** When [pid] started (clock ticks since boot: /proc/<pid>/stat's 22nd field), or 0 where it no longer runs. */
static uint64_t startOf(pid_t pid) {
    char path[64], line[1024];
    snprintf(path, sizeof(path), "/proc/%d/stat", (int)pid);
    int file = open(path, O_RDONLY | O_CLOEXEC);
    if (file < 0) return 0;
    ssize_t n = read(file, line, sizeof(line) - 1);
    close(file);
    if (n <= 0) return 0;
    line[n] = 0;
    // After the command's name, in brackets that may hold anything: the state is the 3rd field, the start the 22nd.
    char *field = strrchr(line, ')');
    if (field == NULL) return 0;
    field++;
    // At the space before the 3rd field; 19 more spaces on is the one before the 22nd.
    for (int i = 3; i < 22 && field != NULL; i++) field = strchr(field + 1, ' ');
    return field == NULL ? 0 : strtoull(field + 1, NULL, 10) + 1;
}

/** The processes [pid] started that still run (each of its threads' /proc children), into [into]: how many. */
static int childrenOf(pid_t pid, pid_t *into, int capacity) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/task", (int)pid);
    DIR *tasks = opendir(path);
    if (tasks == NULL) return 0;
    int count = 0;
    struct dirent *task;
    while ((task = readdir(tasks)) != NULL && count < capacity) {
        if (task->d_name[0] < '0' || task->d_name[0] > '9') continue;
        char children[128];
        snprintf(children, sizeof(children), "/proc/%d/task/%s/children", (int)pid, task->d_name);
        int file = open(children, O_RDONLY | O_CLOEXEC);
        if (file < 0) continue;
        char text[4096];
        ssize_t n = read(file, text, sizeof(text) - 1);
        close(file);
        if (n <= 0) continue;
        text[n] = 0;
        char *next = text;
        while (count < capacity) {
            char *end;
            long child = strtol(next, &end, 10);
            if (end == next) break;
            if (child > 0) into[count++] = (pid_t)child;
            next = end;
        }
    }
    closedir(tasks);
    return count;
}
#endif

static List kept, apart;
static pid_t program, self;
static uint64_t programStarted;

/** Whether the kept [p] still runs: its id is still the process it was kept as. */
static int runs(Process *p) {
    return startOf(p->pid) == p->started;
}

/** Keeps what [parent] started that is not kept yet, and what those started. */
static void follow(pid_t parent) {
    static pid_t children[MAX_CHILDREN];
    int count = childrenOf(parent, children, MAX_CHILDREN);
    size_t first = kept.count;
    for (int i = 0; i < count; i++) {
        pid_t pid = children[i];
        uint64_t started = startOf(pid);
        Process *known = find(&kept, pid);
        if (pid == self || started == 0 || (known != NULL && known->started == started)) continue;
        Process p = {pid, parent, started};
        add(&kept, p);
    }
    // Read out of [children] first: following a child fills it again.
    for (size_t i = first, end = kept.count; i < end; i++) follow(kept.items[i].pid);
}

/** Keeps what the program (while [programRuns]) and every process kept have started since the last look. */
static void look(int programRuns) {
    if (programRuns) follow(program);
    for (size_t i = 0; i < kept.count; i++) {
        if (runs(&kept.items[i])) follow(kept.items[i].pid);
    }
}

/** Whether the kept [p] is the person's: one named apart, or descended from one, by the parents it was kept with. */
static int persons(Process *p) {
    for (int depth = 0; p != NULL && depth < 4096; depth++) {
        if (find(&apart, p->pid) != NULL) return 1;
        if (p->parent == program) return 0;
        p = find(&kept, p->parent);
    }
    return 0;
}

/** Reads what the program says on the pipe ("apart <pid>" lines): 0 once it has closed it (it ended). */
static int hear(int input) {
    static char buffer[4096];
    static size_t held = 0;
    ssize_t n = read(input, buffer + held, sizeof(buffer) - 1 - held);
    if (n == 0) return 0;
    if (n < 0) return errno == EAGAIN || errno == EINTR;
    held += (size_t)n;
    buffer[held] = 0;
    char *line = buffer, *newline;
    while ((newline = strchr(line, '\n')) != NULL) {
        *newline = 0;
        if (strncmp(line, "apart ", 6) == 0) {
            Process p = {(pid_t)strtol(line + 6, NULL, 10), 0, 0};
            if (p.pid > 0) add(&apart, p);
        }
        line = newline + 1;
    }
    held = strlen(line);
    memmove(buffer, line, held);
    if (held == sizeof(buffer) - 1) held = 0;
    return 1;
}

int main(int argc, char **argv) {
    if (argc != 2) {
        fprintf(stderr, "usage: toolkit-keeper <pid>\n");
        return 2;
    }
    program = (pid_t)strtol(argv[1], NULL, 10);
    self = getpid();
    if (program <= 0) return 2;
    // Out of the program's session and process group: what ends them (a terminal's Ctrl+C, its closing) leaves this.
    setsid();
    signal(SIGHUP, SIG_IGN);
    signal(SIGINT, SIG_IGN);
    signal(SIGPIPE, SIG_IGN);
    int input = STDIN_FILENO;
    fcntl(input, F_SETFL, fcntl(input, F_GETFL) | O_NONBLOCK);
    programStarted = startOf(program);
    // Started by the program, which may have ended already.
    if (programStarted == 0) return 0;
    int heard = 1;
    while (heard && startOf(program) == programStarted) {
        look(1);
        struct pollfd wait = {input, POLLIN, 0};
        int ready = poll(&wait, 1, POLL_MS);
        if (ready > 0 && (wait.revents & POLLIN)) heard = hear(input);
        else if (ready > 0 && (wait.revents & (POLLHUP | POLLERR))) heard = 0;
    }
    // The program has ended: what it kept that still runs, and what those start meanwhile, ends, deepest first. Its id
    // may be another process's by now, so what it started is no longer looked for.
    for (int round = 0; round < ROUNDS; round++) {
        look(0);
        int ended = 0;
        for (size_t i = kept.count; i-- > 0;) {
            Process *p = &kept.items[i];
            if (persons(p) || !runs(p)) continue;
            if (kill(p->pid, SIGKILL) == 0) ended++;
        }
        if (ended == 0) break;
        usleep(50000);
    }
    return 0;
}

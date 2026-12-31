// toolkit-keeper: ends a program's processes once the program has ended, however it ended (toolkit.shell.OwnProcesses
// on Linux and macOS, where no job object ends them for it), and starts what the program starts for the person.
//
//   toolkit-keeper <program's pid>
//
// The program starts it as it starts, with a pipe as its standard input, having made itself the leader of a process
// group of its own (where no terminal runs it in its foreground). What the program starts is in that group, and stays in
// it as its starter ends, so once the program has ended the keeper ends the whole group: nothing depends on having seen
// a process. It also follows the program's process tree every POLL_MS (each process whose parent is the program or one it
// keeps, by its id and when it started), for what leaves the group (a daemon's own session). The person's programs are
// never the program's: the program asks the keeper to start them (a "start" record), in a session of their own.
//
// The pipe carries records: "start <n>\n" and n netstrings ("<length>:<bytes>,"): the directory ("" for the keeper's),
// the number of environment entries (-1: the program's, as it started), those entries ("NAME=value"), then the command
// and its arguments. Once the program
// has ended (its end of the pipe closes, or it is gone), the keeper ends every process of its group and every one it
// kept that still runs, deepest first, looks again for what those started meanwhile, and ends itself.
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
#include <sys/wait.h>
#include <unistd.h>
#ifdef __APPLE__
#include <libproc.h>
#include <sys/proc_info.h>
#endif

#define POLL_MS 250
#define ROUNDS 5
#define MAX_CHILDREN 4096
#define MAX_RECORD (1 << 20)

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
/** When [pid] started (microseconds) and its process group, or 0 where it no longer runs. */
static uint64_t startOf(pid_t pid, pid_t *group) {
    struct proc_bsdinfo info;
    if (proc_pidinfo(pid, PROC_PIDTBSDINFO, 0, &info, sizeof(info)) != (int)sizeof(info)) return 0;
    if (group != NULL) *group = (pid_t)info.pbi_pgid;
    return (uint64_t)info.pbi_start_tvsec * 1000000u + (uint64_t)info.pbi_start_tvusec + 1;
}

/** The processes [pid] started that still run, into [into]: how many. */
static int childrenOf(pid_t pid, pid_t *into, int capacity) {
    int bytes = proc_listchildpids(pid, into, capacity * (int)sizeof(pid_t));
    if (bytes <= 0) return 0;
    int count = bytes / (int)sizeof(pid_t);
    return count > capacity ? capacity : count;
}

/** The processes of [group], into [into]: how many. */
static int groupOf(pid_t group, pid_t *into, int capacity) {
    int bytes = proc_listpids(PROC_PGRP_ONLY, (uint32_t)group, into, capacity * (int)sizeof(pid_t));
    if (bytes <= 0) return 0;
    int count = bytes / (int)sizeof(pid_t);
    return count > capacity ? capacity : count;
}
#else
/**
 * When [pid] started (clock ticks since boot, /proc/<pid>/stat's 22nd field) and its process group (the 5th), or 0
 * where it no longer runs.
 */
static uint64_t startOf(pid_t pid, pid_t *group) {
    char path[64], line[1024];
    snprintf(path, sizeof(path), "/proc/%d/stat", (int)pid);
    int file = open(path, O_RDONLY | O_CLOEXEC);
    if (file < 0) return 0;
    ssize_t n = read(file, line, sizeof(line) - 1);
    close(file);
    if (n <= 0) return 0;
    line[n] = 0;
    // After the command's name, in brackets that may hold anything: at the space before the 3rd field.
    char *field = strrchr(line, ')');
    if (field == NULL) return 0;
    field++;
    for (int i = 3; i < 22 && field != NULL; i++) {
        field = strchr(field + 1, ' ');
        if (i == 4 && field != NULL && group != NULL) *group = (pid_t)strtol(field + 1, NULL, 10);
    }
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

/** The processes of [group] (every /proc process whose stat names it), into [into]: how many. */
static int groupOf(pid_t group, pid_t *into, int capacity) {
    DIR *proc = opendir("/proc");
    if (proc == NULL) return 0;
    int count = 0;
    struct dirent *entry;
    while ((entry = readdir(proc)) != NULL && count < capacity) {
        char *end;
        long pid = strtol(entry->d_name, &end, 10);
        if (*end != 0 || pid <= 0) continue;
        pid_t in = 0;
        if (startOf((pid_t)pid, &in) != 0 && in == group) into[count++] = (pid_t)pid;
    }
    closedir(proc);
    return count;
}
#endif

extern char **environ;

static List kept;
static pid_t program, self;
static uint64_t programStarted;
// The program's process group, where it leads one: 0 where it does not (a terminal runs it in its foreground).
static pid_t group;

/** Whether the kept [p] still runs: its id is still the process it was kept as. */
static int runs(Process *p) {
    return startOf(p->pid, NULL) == p->started;
}

/** Keeps what [parent] started that is not kept yet, and what those started. */
static void follow(pid_t parent) {
    static pid_t children[MAX_CHILDREN];
    int count = childrenOf(parent, children, MAX_CHILDREN);
    size_t first = kept.count;
    for (int i = 0; i < count; i++) {
        pid_t pid = children[i];
        uint64_t started = startOf(pid, NULL);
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

/**
 * Starts [argv] for the person, in [directory] where it is not empty, with [environment]: in a session of its own, by
 * a child that ends at once, so the program it runs is no process of the keeper's or the program's.
 */
static void startForPerson(const char *directory, char **environment, char **argv) {
    pid_t starter = fork();
    if (starter < 0) return;
    if (starter == 0) {
        setsid();
        pid_t person = fork();
        if (person == 0) {
            int nothing = open("/dev/null", O_RDWR);
            if (nothing >= 0) {
                dup2(nothing, STDIN_FILENO);
                dup2(nothing, STDOUT_FILENO);
                dup2(nothing, STDERR_FILENO);
                if (nothing > STDERR_FILENO) close(nothing);
            }
            signal(SIGHUP, SIG_DFL);
            signal(SIGINT, SIG_DFL);
            signal(SIGPIPE, SIG_DFL);
            if (directory[0] != 0 && chdir(directory) != 0) _exit(127);
            environ = environment;
            execvp(argv[0], argv);
            _exit(127);
        }
        _exit(0);
    }
    while (waitpid(starter, NULL, 0) < 0 && errno == EINTR) {
    }
}

/** The pipe's bytes not yet taken as a whole record. */
static char *buffer;
static size_t held, room;

/**
 * Reads the netstring at [*at] of [buffer]'s first [held] bytes, moving [*at] past it, and where [take], ends it with a 0
 * in place of its comma: its bytes, NULL where it is not whole yet, or WRONG where it is not a netstring.
 */
#define WRONG ((char *)-1)
static char *netstring(size_t *at, int take) {
    size_t length = 0, i = *at;
    while (i < held && buffer[i] >= '0' && buffer[i] <= '9' && length <= MAX_RECORD) length = length * 10 + (size_t)(buffer[i++] - '0');
    if (i >= held) return NULL;
    if (buffer[i] != ':' || length > MAX_RECORD) return WRONG;
    i++;
    if (i + length >= held) return NULL;
    if (buffer[i + length] != ',') return WRONG;
    if (take) buffer[i + length] = 0;
    *at = i + length + 1;
    return buffer + i;
}

/** Starts what every whole record in [buffer] asks for: 0 where the pipe is not the program's records. */
static int takeRecords(void) {
    size_t at = 0;
    while (at < held) {
        char *newline = memchr(buffer + at, '\n', held - at);
        if (newline == NULL) break;
        if (strncmp(buffer + at, "start ", 6) != 0) return 0;
        long fields = strtol(buffer + at + 6, NULL, 10);
        if (fields < 3 || fields > 65536) return 0;
        size_t first = (size_t)(newline - buffer) + 1, next = first;
        // Whole yet: every field there.
        long got = 0;
        for (; got < fields; got++) {
            char *value = netstring(&next, 0);
            if (value == WRONG) return 0;
            if (value == NULL) break;
        }
        if (got < fields) break;
        char **values = calloc((size_t)fields + 1, sizeof(char *));
        if (values == NULL) exit(70);
        next = first;
        for (long i = 0; i < fields; i++) values[i] = netstring(&next, 1);
        // -1: the keeper's own environment, which is the program's as it started.
        long environmentCount = strtol(values[1], NULL, 10);
        long skip = environmentCount < 0 ? 0 : environmentCount;
        if (environmentCount < -1 || 2 + skip >= fields) {
            free(values);
            return 0;
        }
        char **environment = environ;
        if (environmentCount >= 0) {
            environment = calloc((size_t)environmentCount + 1, sizeof(char *));
            if (environment == NULL) exit(70);
            for (long i = 0; i < environmentCount; i++) environment[i] = values[2 + i];
        }
        startForPerson(values[0], environment, values + 2 + skip);
        if (environment != environ) free(environment);
        free(values);
        at = next;
    }
    memmove(buffer, buffer + at, held - at);
    held -= at;
    return 1;
}

/** Reads what the program writes on the pipe: 0 once it has closed it (it ended). */
static int hear(int input) {
    if (room - held < 65536) {
        room = room == 0 ? 131072 : room * 2;
        if (room > 4 * MAX_RECORD) return 0;
        buffer = realloc(buffer, room);
        if (buffer == NULL) exit(70);
    }
    ssize_t n = read(input, buffer + held, room - held);
    if (n == 0) return 0;
    if (n < 0) return errno == EAGAIN || errno == EINTR;
    held += (size_t)n;
    return takeRecords();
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
    pid_t programGroup = 0;
    programStarted = startOf(program, &programGroup);
    // Started by the program, which may have ended already.
    if (programStarted == 0) return 0;
    group = programGroup == program ? program : 0;
    int heard = 1;
    while (heard && startOf(program, NULL) == programStarted) {
        look(1);
        struct pollfd wait = {input, POLLIN, 0};
        int ready = poll(&wait, 1, POLL_MS);
        if (ready > 0 && (wait.revents & POLLIN)) heard = hear(input);
        else if (ready > 0 && (wait.revents & (POLLHUP | POLLERR))) heard = 0;
    }
    // What it asked for right before it ended, as a program does that starts its new version, may not be read yet.
    struct pollfd left = {input, POLLIN, 0};
    while (heard && poll(&left, 1, 0) > 0 && (left.revents & POLLIN)) heard = hear(input);
    // The program has ended: its group, and what it kept that still runs, ends, deepest first, and again for what those
    // start meanwhile. Its id may be another process's by now, so what it started is no longer looked for.
    static pid_t members[MAX_CHILDREN];
    for (int round = 0; round < ROUNDS; round++) {
        look(0);
        int ended = 0;
        int count = group != 0 ? groupOf(group, members, MAX_CHILDREN) : 0;
        for (int i = 0; i < count; i++) {
            if (members[i] != self && kill(members[i], SIGKILL) == 0) ended++;
        }
        for (size_t i = kept.count; i-- > 0;) {
            Process *p = &kept.items[i];
            if (runs(p) && kill(p->pid, SIGKILL) == 0) ended++;
        }
        if (ended == 0) break;
        usleep(50000);
    }
    return 0;
}

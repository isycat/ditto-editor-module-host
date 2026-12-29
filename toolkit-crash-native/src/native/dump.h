/* A crash's minidump on Windows (dump.c), written by a process of its own. */
#ifndef TOOLKIT_DUMP_H
#define TOOLKIT_DUMP_H

#if defined(_WIN32)
/*
 * The word a program linked with dump.c is started again with to write a dump instead of running (its first argument). After it, and as the
 * arguments of toolkit-dump, the JVM's program: the process's id, the id of the thread that crashed, where its
 * EXCEPTION_POINTERS stand in that process, both ids decimal and the address hexadecimal, and the file in quotes.
 */
#define TOOLKIT_DUMP_WORD L"--toolkit-crash-dump"

/*
 * Whether this program can be started again so: 1. Called by crash.c, which so links dump.c in, and looked up by name in the
 * running program where the crash handler is in a library it loaded: toolkit-single-native's launcher, which runs a
 * native program's library in its own process, holds dump.c too.
 */
__declspec(dllexport) int toolkit_dump_linked(void);
#endif

#endif

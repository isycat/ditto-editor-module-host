/*
 * The native crash handler (crash.c), as a Kotlin/Native program calls it (toolkit-crash's cinterop, crash.def). A JVM
 * calls the same handler through JNI instead (NativeCrashHandler.kt), built with TOOLKIT_CRASH_JNI.
 */
#ifndef TOOLKIT_CRASH_H
#define TOOLKIT_CRASH_H

#include <stddef.h>
#include <stdint.h>

/*
 * Installs the handler for the program [app], writing a crash's report into the directory [into], with the breadcrumbs
 * in [breadcrumbs] ([size] bytes in CrashContext's layout, kept for the process's life). Every crash signal on Linux and
 * macOS, and every exception no handler takes on Windows, is reported, then passed on. Returns 1 once in place.
 */
int toolkit_crash_install(const char *into, const char *app, const uint8_t *breadcrumbs, size_t size);

/* Reads the breadcrumbs from [breadcrumbs] from now on: a run ending cleanly moves them out of its file before removing it. */
void toolkit_crash_retarget(const uint8_t *breadcrumbs, size_t size);

/*
 * Says each crash from now on in one line at the end of [file] too, the program's log, as its report is written: what
 * happened, where, and that its report is in [reports]. The log of a run that crashed then says so itself.
 */
void toolkit_crash_tell(const char *file, const char *reports);

/* Writes a report of the process as it is now into [into], for [reason], and goes on: every thread's native stack. */
int toolkit_crash_report(const char *into, const char *reason);

/* Ends the process as a crash of [kind] does: 1 a call through a null function pointer, 2 a write to address 0 on a
 * thread of its own, 3 a call through a null function pointer on a thread of its own, 4 abort(). */
void toolkit_crash_on_purpose(int kind);

/*
 * The address of a void (const char *reason), which reports [reason] with every thread's stack, then ends the process: for
 * a library that would end it itself, which on Windows can pass every handler (Rust's abort).
 */
void *toolkit_crash_aborts(void);

/* The time, in milliseconds since 1970, allocating nothing. */
int64_t toolkit_crash_now(void);

#endif

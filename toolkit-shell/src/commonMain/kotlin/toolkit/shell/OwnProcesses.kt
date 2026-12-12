package toolkit.shell

/**
 * The processes a program starts are its own: each one ends with the program, however it ends (it quits, fails, or is
 * killed), so none runs on after it. A tool it runs, a language server, a build daemon it reads a build with, and what
 * those start in turn, all of it. What it opens for the person ([Outside]: their browser, their file manager, a program
 * they asked for) is theirs and runs on.
 *
 * On Windows a job object the program puts itself in, which ends every process in it once the program's last handle
 * to it closes: the system does it, as the program's process ends however it ends. [Outside] starts what is the
 * person's out of it (`CREATE_BREAKAWAY_FROM_JOB`). On Linux the program is its processes' subreaper, so what they leave
 * running stays its child, and each is stopped as the program ends; the single-file launcher, which outlives a program
 * that fails, stops what is left after it. On macOS each is stopped as the program ends.
 */
expect object OwnProcesses {
    /** Makes every process this program starts from now on its own. Called once, first thing in its `main`. */
    fun contain()
}

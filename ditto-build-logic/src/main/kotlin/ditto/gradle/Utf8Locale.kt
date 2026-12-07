package ditto.gradle

import org.gradle.process.ProcessForkOptions

/**
 * File names in every character, for the programs a build starts on Linux: Java reads and writes file names in the
 * locale's character set, fixed as it starts, so under one that is not UTF-8 (the C or POSIX locale of a container or a
 * bare session) a name outside it cannot even be named. Where the build's own Java runs under such a locale, each test
 * and program it starts runs with C.UTF-8's characters, the rest of the locale as it was, as the single-file
 * launcher starts an app (toolkit-single-native, utf8FileNames).
 */
object Utf8Locale {
    private val needed: Boolean by lazy {
        System.getProperty("os.name").orEmpty().startsWith("Linux") &&
            !System.getProperty("sun.jnu.encoding").orEmpty().replace("-", "").equals("UTF8", ignoreCase = true)
    }

    /** Sets [options]'s environment so the program it starts names files in UTF-8; nothing where it already would. */
    fun apply(options: ProcessForkOptions) {
        if (!needed) return
        val environment = options.environment
        // LC_ALL wins over LC_CTYPE: what it named moves to LANG, below it, keeping the language and the rest.
        (environment.remove("LC_ALL") as? String)?.takeIf { it.isNotEmpty() }?.let { environment["LANG"] = it }
        environment["LC_CTYPE"] = "C.UTF-8"
    }
}

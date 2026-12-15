package com.isycat.editormodule.bridge

import com.isycat.editormodule.services.ServiceCodec
import com.isycat.editormodule.services.ServicePart
import kotlinx.coroutines.runBlocking
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.programDirectory
import toolkit.files.systemFiles

/**
 * The JVM program a native program carries beside itself, started inside the native program's process (the module
 * bridge): the JVM program's app directory and Java runtime, as jpackage lays them out, run as the JVM program's
 * launcher [launcher] (its `<launcher>.cfg`) runs them, with the jars and Java options it names ([JvmLaunch]). The JVM is
 * told the program's product and the person's directory of it, as the JVM launcher tells it, and [options] besides
 * (`-Djava.awt.headless=true` for a JVM that opens no window). Nothing where the program carries no app directory, as a
 * test's program does not. The JVM starts on the first [service] call, never before.
 */
class JvmBeside(launcher: String, private val options: List<String> = emptyList()) {
    private class Carried(val bridge: ModuleBridge, val classPath: List<String>)

    private val cfg = "$launcher.cfg"

    // The JVM launcher's .cfg, with the directory the program is in; null where the program carries none.
    private val launch: Pair<FilePath, JvmLaunch>? by lazy {
        runBlocking {
            val root = programDirectory() ?: return@runBlocking null
            val app = APP_DIRECTORIES.map(root::resolve).firstOrNull { systemFiles.kind(it.resolve(cfg)) == FileKind.FILE } ?: return@runBlocking null
            root to JvmLaunch.read(systemFiles.read(app.resolve(cfg)).decodeToString(), app = app.text, root = root.text)
        }
    }

    /** Whether the program carries the JVM program: its app directory and launcher's .cfg are beside it. */
    val carried: Boolean get() = launch != null

    /** The JVM launcher's Java options, as its .cfg names them; none where the program carries none. */
    val launcherOptions: List<String> get() = launch?.second?.options.orEmpty()

    /** The JVM program's jars, as its .cfg names them, read without starting the JVM; none where the program carries none. */
    val classPath: List<String> get() = launch?.second?.classPath.orEmpty()

    private val started: Carried? by lazy {
        runBlocking {
            val (root, launch) = launch ?: return@runBlocking null
            val runtime = RUNTIME_DIRECTORIES.map(root::resolve).firstOrNull { systemFiles.kind(it) == FileKind.DIRECTORY }?.text
            val told = launch.options + listOf(
                "-Dtoolkit.product=${Product.id}", "-Dtoolkit.company=${Product.company}",
                "-D${Product.id}.preferences.home=${Product.home().text}",
            ) + options
            Carried(ModuleBridge(runtime, told), launch.classPath)
        }
    }

    /** The service [codec] speaks for, its JVM end [implementation]; null where the program carries no JVM. */
    fun <S : Any> service(codec: ServiceCodec<S>, implementation: String): S? =
        started?.let { it.bridge.service(codec, ServicePart.Jvm(it.classPath, implementation)) }

    private companion object {
        // Where jpackage lays out the app directory and the runtime, on Windows and on Linux.
        val APP_DIRECTORIES = listOf("app", "lib/app")
        val RUNTIME_DIRECTORIES = listOf("runtime", "lib/runtime")
    }
}

/**
 * What a jpackage launcher's .cfg says to run: its jars in order ([classPath], one a line, the main jar first) and its
 * Java options, with `$APPDIR` (its app directory, [app]) and `$ROOTDIR` (the image, [root]) put in as its launcher puts them.
 */
class JvmLaunch(val classPath: List<String>, val options: List<String>) {
    companion object {
        fun read(cfg: String, app: String, root: String): JvmLaunch {
            fun placed(value: String) = value.replace("\$APPDIR", app).replace("\$ROOTDIR", root)
            val classPath = ArrayList<String>()
            val options = ArrayList<String>()
            var section = ""
            for (raw in cfg.lineSequence()) {
                val line = raw.trim()
                if (line.startsWith("[") && line.endsWith("]")) { section = line; continue }
                val key = line.substringBefore('=', "").trim()
                val value = line.substringAfter('=', "").trim()
                when {
                    section == "[Application]" && (key == "app.mainjar" || key == "app.classpath") -> classPath += placed(value)
                    section == "[JavaOptions]" && key == "java-options" -> options += placed(value)
                }
            }
            return JvmLaunch(classPath.distinct(), options)
        }
    }
}

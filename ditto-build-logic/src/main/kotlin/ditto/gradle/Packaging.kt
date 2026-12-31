package ditto.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import org.gradle.process.CommandLineArgumentProvider

/**
 * What a program's packaged image (jpackage's app image) leaves out on the platform it is packaged on, so a package holds
 * what runs there and nothing else, and where jpackage lays its parts out.
 */
object Packaging {
    /** The build logic's own version, which the packaging tool it runs is taken at (com.isycat:toolkit-package). */
    val VERSION: String = Packaging::class.java.`package`.implementationVersion ?: "0.1.0-SNAPSHOT"

    /**
     * The modules of the editor-module host's repository (group com.isycat), its maker's own: a program taking them
     * ships them with no notice of others' work, their own native libraries' notices aside.
     */
    val OWN_MODULES = listOf("editor-module-api", "editor-module-host", "editor-module-frame", "editor-module-bridge", "toolkit")

    /**
     * The system the package is for, as an `os.name` value: this machine's, unless `-Dditto.package.os` names another
     * ("Windows", "Mac OS X", "Linux"), as a package built across systems does (a Windows package from Linux: its natives,
     * layout and launcher names are the target's). The processor is this machine's.
     */
    val TARGET_OS: String = System.getProperty("ditto.package.os") ?: System.getProperty("os.name")

    /** The platform id ([ZigToolchain.platform]) of [TARGET_OS]: `windows-x86_64`, `linux-x86_64`, ... */
    fun targetPlatform(): String = ZigToolchain.platform().substringAfter('-').let { arch -> "${platformOf(TARGET_OS)}-$arch" }

    private val windows = TARGET_OS.startsWith("Windows")
    private val mac = TARGET_OS.startsWith("Mac")

    /** The single-file program [app] ships as on this platform: `<app>.exe` on Windows, `<app>` elsewhere. */
    fun program(app: String): String = if (windows) "$app.exe" else if (mac) "$app.app" else app

    /**
     * The directory jpackage makes of [app] in its destination (`--type app-image`): `<app>`, or on macOS the app bundle
     * `<app>.app`, which macOS shows and starts as one program.
     */
    fun image(app: String): String = if (mac) "$app.app" else app

    /**
     * Where [app]'s image ([image]) keeps its launcher, as jpackage lays it out: `<app>.exe` on Windows,
     * `Contents/MacOS/<app>` in a macOS bundle, `bin/<app>` on Linux.
     */
    fun launcher(app: String): String = when {
        windows -> "$app.exe"
        mac -> "Contents/MacOS/$app"
        else -> "bin/$app"
    }

    /**
     * jpackage's options naming the app's bundle on macOS by [identifier] (`com.isycat.dittocode`), which the Dock,
     * LaunchServices and the person's settings
     * know it by from version to version; none elsewhere.
     */
    fun macIdentity(identifier: String): List<String> = if (mac) listOf("--mac-package-identifier", identifier) else emptyList()

    /** Where an image keeps its app directory (the jars, the launcher's .cfg, `$APPDIR`), as jpackage lays it out. */
    val APP_DIRECTORY: String = when {
        windows -> "app"
        mac -> "Contents/app"
        else -> "lib/app"
    }

    /** Where an image keeps its Java runtime's home, as jpackage lays it out. */
    val RUNTIME_DIRECTORY: String = if (mac) "Contents/runtime/Contents/Home" else "runtime"

    /** The icon jpackage takes on this platform, of those the program's icon task writes into [directory]: `<name>.ico`, `.icns` or `.png`. */
    fun icon(directory: java.io.File, name: String): java.io.File =
        java.io.File(directory, name + if (windows) ".ico" else if (mac) ".icns" else ".png")

    /**
     * Seals the macOS bundle [image] again once files in it have changed after jpackage made it (the launcher's options,
     * a class archive, native libraries unpacked): jpackage signs it, ad hoc, and a file changed since breaks the seal,
     * so the bundle is signed again, ad hoc, as every Mac can (codesign). Nothing on other platforms.
     */
    fun resign(image: java.io.File) {
        if (!mac) return
        val process = ProcessBuilder("codesign", "--force", "--deep", "--sign", "-", image.absolutePath).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "codesign could not sign $image again:\n$log" }
    }

    /**
     * Declares in the macOS bundle [image]'s Info.plist the files it opens without owning them, as the IDE opens code:
     * each extension of [table] (a line each, its fields between tabs: extension, what it is, and more; `#` a comment)
     * as a document type it edits whose handler rank is Alternate, so Finder lists it under Open With and never makes it
     * a file's default. Nothing on other platforms, nor where the bundle already says so.
     */
    fun declareOpens(image: java.io.File, table: String, docIconIcns: java.io.File? = null) {
        if (!mac) return
        val iconName = docIconIcns?.takeIf { it.isFile }?.let { icns ->
            val resources = image.resolve("Contents/Resources").apply { mkdirs() }
            icns.copyTo(resources.resolve(icns.name), overwrite = true)
            icns.nameWithoutExtension
        }
        val plist = image.resolve("Contents/Info.plist")
        plist.writeText(openedTypes(plist.readText(), table, iconName))
    }

    /** [plist] declaring [table]'s files ([declareOpens]) in place of any document types it declared. */
    fun openedTypes(plist: String, table: String, docIconName: String? = null): String {
        val rows = table.lines().map { it.substringBefore('#').trimEnd() }.filter { it.isNotBlank() }.map { it.split('\t') }
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            // jpackage's plist names Apple's DTD, which is never fetched.
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(plist)))
        val dict = (0 until document.documentElement.childNodes.length).map { document.documentElement.childNodes.item(it) }
            .filterIsInstance<org.w3c.dom.Element>().first { it.tagName == "dict" }
        fun element(tag: String, text: String? = null) = document.createElement(tag).also { if (text != null) it.textContent = text }
        val children = (0 until dict.childNodes.length).map { dict.childNodes.item(it) }.filterIsInstance<org.w3c.dom.Element>()
        children.indexOfFirst { it.tagName == "key" && it.textContent == "CFBundleDocumentTypes" }.takeIf { it >= 0 }?.let { at ->
            dict.removeChild(children[at + 1])
            dict.removeChild(children[at])
        }
        val types = element("array")
        for ((extension, description) in rows.groupBy({ it[1] }, { it[0] }).entries.map { it.value to it.key }) {
            types.appendChild(element("dict").apply {
                appendChild(element("key", "CFBundleTypeName")); appendChild(element("string", description))
                appendChild(element("key", "CFBundleTypeRole")); appendChild(element("string", "Editor"))
                appendChild(element("key", "LSHandlerRank")); appendChild(element("string", "Alternate"))
                if (docIconName != null) {
                    appendChild(element("key", "CFBundleTypeIconFile")); appendChild(element("string", docIconName))
                }
                appendChild(element("key", "CFBundleTypeExtensions")); appendChild(element("array").apply { extension.forEach { appendChild(element("string", it)) } })
            })
        }
        dict.appendChild(element("key", "CFBundleDocumentTypes"))
        dict.appendChild(types)
        val out = java.io.StringWriter()
        javax.xml.transform.TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(javax.xml.transform.OutputKeys.INDENT, "yes")
            document.doctype?.let { setOutputProperty(javax.xml.transform.OutputKeys.DOCTYPE_PUBLIC, it.publicId); setOutputProperty(javax.xml.transform.OutputKeys.DOCTYPE_SYSTEM, it.systemId) }
        }.transform(javax.xml.transform.dom.DOMSource(document), javax.xml.transform.stream.StreamResult(out))
        return out.toString()
    }

    /**
     * One document type a macOS bundle declares in its `Info.plist`: [extension] (no dot), human [description],
     * [mimeType], uniform type [identifier] (e.g. `com.isycat.dittocad.document`), whether the app [owns] the type
     * (`LSHandlerRank = Owner` + `UTExportedTypeDeclarations` vs `Alternate`), and whether Finder Quick Look should
     * invoke the bundled thumbnail extension ([thumbnail]).
     */
    data class MacDocumentType(
        val extension: String,
        val description: String,
        val mimeType: String,
        val identifier: String,
        val owns: Boolean = true,
        val thumbnail: Boolean = false,
        val conformsTo: List<String> = listOf("public.data"),
    )

    /**
     * Declares [types] in the macOS bundle [image]'s `Contents/Info.plist`, copies [docIconIcns] (the light
     * folded-page `.icns`) into `Contents/Resources/` and wires `CFBundleTypeIconFile` / `UTTypeIconFile`, and
     * (when running on macOS and any type has [MacDocumentType.thumbnail]) compiles and embeds the Quick Look
     * thumbnail extension (`Contents/PlugIns/<appName>Thumbnailer.appex`) from [thumbnailerSource].
     * Call [resign] after this so the bundle and `.appex` share a valid ad-hoc signature.
     */
    fun declareDocumentTypes(
        image: java.io.File,
        types: List<MacDocumentType>,
        docIconIcns: java.io.File? = null,
        bundleId: String? = null,
        appName: String = image.name.removeSuffix(".app"),
        thumbnailerSource: java.io.File? = null,
    ) {
        if (!mac || types.isEmpty()) return
        val iconName = docIconIcns?.takeIf { it.isFile }?.let { icns ->
            val resources = image.resolve("Contents/Resources").apply { mkdirs() }
            val dest = resources.resolve(icns.name)
            icns.copyTo(dest, overwrite = true)
            icns.nameWithoutExtension
        }
        val plist = image.resolve("Contents/Info.plist")
        plist.writeText(documentTypesPlist(plist.readText(), types, iconName))

        val thumbUtis = types.filter { it.thumbnail }.map { it.identifier }.distinct()
        if (thumbUtis.isNotEmpty() && bundleId != null && thumbnailerSource != null && thumbnailerSource.isFile) {
            bundleMacThumbnailer(image, bundleId, appName, thumbUtis, thumbnailerSource)
        }
    }

    /** Rewrites `CFBundleDocumentTypes` and `UTExportedTypeDeclarations` in [plist] for [types] and optional [docIconName]. */
    fun documentTypesPlist(plist: String, types: List<MacDocumentType>, docIconName: String? = null): String {
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(plist)))
        val dict = (0 until document.documentElement.childNodes.length).map { document.documentElement.childNodes.item(it) }
            .filterIsInstance<org.w3c.dom.Element>().first { it.tagName == "dict" }
        fun element(tag: String, text: String? = null) = document.createElement(tag).also { if (text != null) it.textContent = text }
        fun removeKey(name: String) {
            val kids = (0 until dict.childNodes.length).map { dict.childNodes.item(it) }.filterIsInstance<org.w3c.dom.Element>()
            kids.indexOfFirst { it.tagName == "key" && it.textContent == name }.takeIf { it >= 0 }?.let { at ->
                dict.removeChild(kids[at + 1])
                dict.removeChild(kids[at])
            }
        }
        removeKey("CFBundleDocumentTypes")
        removeKey("UTExportedTypeDeclarations")

        val docTypesArray = element("array")
        for ((uti, group) in types.groupBy { it.identifier }) {
            val first = group.first()
            docTypesArray.appendChild(element("dict").apply {
                appendChild(element("key", "CFBundleTypeName")); appendChild(element("string", first.description))
                appendChild(element("key", "CFBundleTypeRole")); appendChild(element("string", "Editor"))
                appendChild(element("key", "LSHandlerRank")); appendChild(element("string", if (first.owns) "Owner" else "Alternate"))
                if (docIconName != null) {
                    appendChild(element("key", "CFBundleTypeIconFile")); appendChild(element("string", docIconName))
                }
                appendChild(element("key", "LSItemContentTypes")); appendChild(element("array").apply { appendChild(element("string", uti)) })
                appendChild(element("key", "CFBundleTypeExtensions")); appendChild(element("array").apply {
                    group.map { it.extension }.distinct().forEach { appendChild(element("string", it)) }
                })
            })
        }
        dict.appendChild(element("key", "CFBundleDocumentTypes"))
        dict.appendChild(docTypesArray)

        val owned = types.filter { it.owns }.groupBy { it.identifier }
        if (owned.isNotEmpty()) {
            val exported = element("array")
            for ((uti, group) in owned) {
                val first = group.first()
                exported.appendChild(element("dict").apply {
                    appendChild(element("key", "UTTypeIdentifier")); appendChild(element("string", uti))
                    appendChild(element("key", "UTTypeDescription")); appendChild(element("string", first.description))
                    if (docIconName != null) {
                        appendChild(element("key", "UTTypeIconFile")); appendChild(element("string", docIconName))
                    }
                    appendChild(element("key", "UTTypeConformsTo")); appendChild(element("array").apply {
                        first.conformsTo.forEach { appendChild(element("string", it)) }
                    })
                    appendChild(element("key", "UTTypeTagSpecification")); appendChild(element("dict").apply {
                        appendChild(element("key", "public.filename-extension")); appendChild(element("array").apply {
                            group.map { it.extension }.distinct().forEach { appendChild(element("string", it)) }
                        })
                        appendChild(element("key", "public.mime-type")); appendChild(element("string", first.mimeType))
                    })
                })
            }
            dict.appendChild(element("key", "UTExportedTypeDeclarations"))
            dict.appendChild(exported)
        }

        val out = java.io.StringWriter()
        javax.xml.transform.TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(javax.xml.transform.OutputKeys.INDENT, "yes")
            document.doctype?.let { setOutputProperty(javax.xml.transform.OutputKeys.DOCTYPE_PUBLIC, it.publicId); setOutputProperty(javax.xml.transform.OutputKeys.DOCTYPE_SYSTEM, it.systemId) }
        }.transform(javax.xml.transform.dom.DOMSource(document), javax.xml.transform.stream.StreamResult(out))
        return out.toString()
    }

    /** Extracts `toolkit/single/native/macos/thumbnailer_mac.m` from `toolkit-single-native` among [jars] into [destDir]. */
    fun extractMacThumbnailerSource(jars: Iterable<java.io.File>, destDir: java.io.File): java.io.File? {
        val resource = "toolkit/single/native/macos/thumbnailer_mac.m"
        for (jar in jars) {
            if (!jar.isFile || !jar.name.endsWith(".jar")) continue
            java.util.zip.ZipFile(jar).use { zip ->
                val entry = zip.getEntry(resource) ?: return@use
                val out = destDir.apply { mkdirs() }.resolve("thumbnailer_mac.m")
                zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                return out
            }
        }
        return null
    }

    /** Compiles [source] (`thumbnailer_mac.m`) into `Contents/PlugIns/<appName>Thumbnailer.appex` inside [image] on macOS. */
    fun bundleMacThumbnailer(
        image: java.io.File,
        bundleId: String,
        appName: String,
        thumbnailUtis: List<String>,
        source: java.io.File,
    ) {
        if (!mac || thumbnailUtis.isEmpty()) return
        val name = "${appName}Thumbnailer"
        val appex = image.resolve("Contents/PlugIns/$name.appex")
        val macOsDir = appex.resolve("Contents/MacOS").apply { mkdirs() }
        val bin = macOsDir.resolve(name)
        val cmd = listOf(
            "xcrun", "clang", "-fobjc-arc", "-O2", "-e", "_NSExtensionMain",
            "-framework", "Foundation", "-framework", "QuickLookThumbnailing",
            "-framework", "ImageIO", "-framework", "CoreGraphics",
            source.absolutePath, "-o", bin.absolutePath,
        )
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val log = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "macOS Quick Look thumbnailer compile failed:\n$log" }
        val utiXml = thumbnailUtis.joinToString("\n") { "                <string>$it</string>" }
        appex.resolve("Contents/Info.plist").writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
                <key>CFBundleDevelopmentRegion</key>
                <string>en</string>
                <key>CFBundleDisplayName</key>
                <string>$appName Thumbnails</string>
                <key>CFBundleExecutable</key>
                <string>$name</string>
                <key>CFBundleIdentifier</key>
                <string>$bundleId.thumbnailer</string>
                <key>CFBundleInfoDictionaryVersion</key>
                <string>6.0</string>
                <key>CFBundleName</key>
                <string>$name</string>
                <key>CFBundlePackageType</key>
                <string>XPC!</string>
                <key>CFBundleShortVersionString</key>
                <string>1.0</string>
                <key>CFBundleVersion</key>
                <string>1</string>
                <key>NSExtension</key>
                <dict>
                    <key>NSExtensionAttributes</key>
                    <dict>
                        <key>QLSupportedContentTypes</key>
                        <array>
            $utiXml
                        </array>
                        <key>QLThumbnailMinimumDimension</key>
                        <integer>0</integer>
                    </dict>
                    <key>NSExtensionPointIdentifier</key>
                    <string>com.apple.quicklook.thumbnail</string>
                    <key>NSExtensionPrincipalClass</key>
                    <string>DittoThumbnailProvider</string>
                </dict>
            </dict>
            </plist>
            """.trimIndent() + "\n",
        )
    }

    /** The platforms the libraries a program takes ship native code for, as their jars name them. */
    private val PLATFORMS = mapOf(
        "windows" to listOf("natives-windows", "runtime-windows"),
        "linux" to listOf("natives-linux", "runtime-linux"),
        "macos" to listOf("natives-macos", "runtime-macos"),
    )

    /** The platform [os], a value of the `os.name` property, is. */
    fun platformOf(os: String): String = when {
        os.startsWith("Windows") -> "windows"
        os.startsWith("Mac") -> "macos"
        else -> "linux"
    }

    /**
     * Patterns for the jars of native libraries for every platform but the one [os] names (LWJGL's natives, Skia's
     * runtimes), which never load there: a Windows package carries no Linux libraries.
     */
    fun otherPlatformNatives(os: String = TARGET_OS): List<String> {
        val here = platformOf(os)
        return PLATFORMS.filterKeys { it != here }.values.flatten().map { "*-$it*.jar" }
    }

    /**
     * Files a Java runtime made for Windows carries only for Windows 7 and 8: the Universal C Runtime and its
     * `api-ms-win` forwarders, which Windows 10 and later always take from the system whatever an application ships,
     * and Java 21 runs on Windows 10 and later alone. Relative to the runtime's directory.
     */
    val WINDOWS_UCRT = listOf("bin/api-ms-win-*.dll", "bin/ucrtbase.dll")

    /**
     * The Java options a packaged image's launcher passes so JNA loads its native library from the image's app directory,
     * where [unpackJna] puts it, rather than from its jar. From its jar, JNA writes the library to a temporary file at
     * every start, and making that file seeds Java's SecureRandom, which on Windows lists every network adapter: on a
     * PC with Hyper-V, WSL and VPN adapters the first JNA call took 1.55 s, 0.13 s with the library unpacked (measured
     * 2026-11-11 on the IDE, whose opening card showed 2.1 s after its JVM started). With `jna.nounpack` a missing
     * library fails at once rather than falling back to the slow path unnoticed. None on macOS, whose app bundles
     * jpackage seals: a file added to one breaks its signature, so JNA unpacks there as before.
     */
    val JNA_OPTIONS: List<String> = if (platformOf(TARGET_OS) == "macos") emptyList() else listOf("-Djna.boot.library.path=\$APPDIR", "-Djna.nounpack=true")

    /**
     * The Java options an image's launcher passes, so the native libraries it carries load from its app directory, where
     * [unpackNativeJars] and [unpackJna] put them, and none is ever written out of a jar as it starts: JNA's
     * ([JNA_OPTIONS]), LWJGL's, Skia's and the toolkit's and the program's own (toolkit.libraries.NativeLibraries). From their jars, LWJGL writes its libraries to the temporary directory and Skia
     * its 24-30 MB library to `~/.skiko`, hidden files of the person's that no install removes; LWJGL does so whenever its
     * natives jar is on the class path, whatever `org.lwjgl.librarypath` says, so the image carries the libraries in place
     * of those jars. Nor does the JVM write its performance data (hsperfdata), which goes to the system's temporary directory
     * whatever `java.io.tmpdir` says: application data on Windows.
     */
    val NATIVE_OPTIONS: List<String> = JNA_OPTIONS +
        listOf("-Dorg.lwjgl.librarypath=\$APPDIR", "-Dskiko.library.path=\$APPDIR", "-Dtoolkit.libraries=\$APPDIR", "-XX:-UsePerfData")

    /**
     * The directories of the toolkit's and the program's own native libraries in their jars (`toolkit/crash/native/<platform>/`,
     * `ditto/ide/native/<platform>/`), each loaded
     * by toolkit.libraries.NativeLibraries. The launcher stubs' (`toolkit/single/native`) are programs the tools
     * write out, not libraries, and stay in their jar.
     */
    private val OWN_LIBRARIES = Regex("(?!toolkit/single/)[a-z]+/[^/]+/native/([a-z]+-[a-z0-9_]+)/([^/]+)")

    /** A platform's directory of them, which goes with its libraries. */
    private val PLATFORM_DIRECTORY = Regex("(?!toolkit/single/)[a-z]+/[^/]+/native/[a-z]+-[a-z0-9_]+/")

    /** An LWJGL natives jar (`lwjgl-glfw-3.3.6-natives-linux.jar`) or Skia's runtime (`skiko-awt-runtime-linux-x64-0.150.2.jar`). */
    private val NATIVE_JAR = Regex(".+-natives-[a-z0-9-]+\\.jar|skiko-awt-runtime-.+\\.jar")

    /**
     * Replaces each LWJGL natives jar and Skia runtime jar in [directory], the jars an image is packaged from, with the
     * libraries it holds for this machine's processor ([NATIVE_OPTIONS] loads them from the app directory): LWJGL's under
     * `<system>/<processor>/` in its jar, Skia's (with the ICU data it reads on Windows) at its jar's root, for the
     * processor its name says, and the toolkit's and the program's own for this system ([unpackOwnLibraries]). Each file keeps its time
     * in the jar. Fails where two jars hold a library of one name.
     */
    fun unpackNativeJars(directory: java.io.File) {
        val processor = when (val arch = System.getProperty("os.arch")) {
            "amd64", "x86_64" -> "x64"
            "aarch64", "arm64" -> "arm64"
            else -> arch
        }
        val jars = directory.listFiles { file -> file.isFile && NATIVE_JAR.matches(file.name) }.orEmpty().sortedBy { it.name }
        val from = HashMap<String, String>()
        for (jar in jars) {
            val skia = jar.name.startsWith("skiko-awt-runtime-")
            if (!skia || "-$processor-" in jar.name) java.util.zip.ZipFile(jar).use { zip ->
                for (entry in zip.entries()) {
                    val parts = entry.name.split('/')
                    val file = parts.last()
                    if (entry.isDirectory || parts.first() == "META-INF" || file.endsWith(".sha1") || file.endsWith(".sha256") || file.endsWith(".git")) continue
                    if (if (skia) parts.size != 1 else parts.size < 3 || parts[1] != processor) continue
                    from.put(file, jar.name)?.let { error("$directory: $it and ${jar.name} both hold a library $file") }
                    val target = java.io.File(directory, file)
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                    target.setLastModified(entry.time)
                }
            }
            check(jar.delete()) { "$jar could not be removed once unpacked" }
        }
        unpackOwnLibraries(directory, from)
    }

    /**
     * Takes the toolkit's and the program's own native libraries for this machine ([OWN_LIBRARIES]) out of their jars in [directory] into
     * it, beside the jars, and every system's out of the jars: a jar left with nothing else goes, one with more (the
     * IDE's notices) stays without them. [from] names the jar each library already in [directory] came from.
     */
    private fun unpackOwnLibraries(directory: java.io.File, from: MutableMap<String, String>) {
        val platform = targetPlatform()
        for (jar in directory.listFiles { file -> file.isFile && file.name.endsWith(".jar") }.orEmpty().sortedBy { it.name }) {
            val (libraries, rest) = java.util.zip.ZipFile(jar).use { zip ->
                zip.entries().toList().filter { !PLATFORM_DIRECTORY.matches(it.name) }.partition { OWN_LIBRARIES.matches(it.name) }
            }
            if (libraries.isEmpty()) continue
            java.util.zip.ZipFile(jar).use { zip ->
                for (entry in libraries) {
                    val (system, file) = OWN_LIBRARIES.matchEntire(entry.name)!!.destructured
                    if (system != platform) continue
                    from.put(file, jar.name)?.let { error("$directory: $it and ${jar.name} both hold a library $file") }
                    val target = java.io.File(directory, file)
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                    target.setLastModified(entry.time)
                }
            }
            val kept = rest.filter { !it.isDirectory && !it.name.startsWith("META-INF/") }
            if (kept.isEmpty()) {
                check(jar.delete()) { "$jar could not be removed once unpacked" }
                continue
            }
            val without = java.io.File(directory, "${jar.name}.partial")
            java.util.zip.ZipFile(jar).use { zip ->
                java.util.zip.ZipOutputStream(without.outputStream()).use { out ->
                    for (entry in rest) {
                        out.putNextEntry(java.util.zip.ZipEntry(entry.name).apply { time = entry.time })
                        if (!entry.isDirectory) zip.getInputStream(entry).use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }
            }
            val time = jar.lastModified()
            java.nio.file.Files.move(without.toPath(), jar.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            jar.setLastModified(time)
        }
    }

    /** JNA's directory in its jar for the platform this build runs on, as com.sun.jna.Platform.RESOURCE_PREFIX names it. */
    private fun jnaPrefix(): String {
        val os = when (platformOf(TARGET_OS)) {
            "windows" -> "win32"
            "macos" -> "darwin"
            else -> "linux"
        }
        val arch = when (val arch = System.getProperty("os.arch")) {
            "amd64", "x86_64" -> "x86-64"
            "aarch64", "arm64" -> "aarch64"
            else -> arch
        }
        return "$os-$arch"
    }

    /**
     * Unpacks JNA's native library for this platform from the JNA jar in [app], an image's app directory, into [app]
     * itself, where [JNA_OPTIONS] has JNA load it; nothing on macOS (see [JNA_OPTIONS]). Fails where [app] has no JNA
     * jar or the jar no library for this platform.
     */
    fun unpackJna(app: java.io.File) {
        if (JNA_OPTIONS.isEmpty()) return
        val jar = app.listFiles { file -> file.name.matches(Regex("jna-\\d[\\d.]*\\.jar")) }?.singleOrNull()
            ?: error("$app has no single JNA jar (jna-<version>.jar) to unpack JNA's native library from")
        val prefix = "com/sun/jna/${jnaPrefix()}/"
        java.util.zip.ZipFile(jar).use { zip ->
            val entry = zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(prefix) }.singleOrNull()
                ?: error("${jar.name} has no single native library under $prefix")
            zip.getInputStream(entry).use { input -> java.io.File(app, entry.name.substringAfterLast('/')).outputStream().use { input.copyTo(it) } }
        }
    }
}

/**
 * The packaging tool (com.isycat:toolkit-package, toolkit.packaging.Cli) at the build logic's own version, as [project]
 * runs it; in the build of the modules themselves, their own project.
 */
internal fun packagingTool(project: Project): org.gradle.api.artifacts.Configuration = project.configurations.maybeCreate("packagingTool").apply {
    isCanBeConsumed = false
    isCanBeResolved = true
    if (dependencies.isEmpty()) {
        val own = project.rootProject.findProject(":toolkit-package")
        project.dependencies.add(name, if (own != null) project.dependencies.project(mapOf("path" to own.path)) else "com.isycat:toolkit-package:${Packaging.VERSION}")
    }
}

/**
 * The packaging tool's jars, which hold the toolkit's programs (the desktop program a training start runs on, [ClassArchive.desktopProgram]),
 * declared as inputs of this task.
 */
fun Exec.packagingToolJars(): org.gradle.api.file.FileCollection =
    project.files(packagingTool(project)).also { inputs.files(it).withPropertyName("packagingTool") }

/**
 * Registers [name], which writes the app directory [directory] jpackage made as one program [program] that unpacks it
 * once into apps beside itself (toolkit.packaging.SingleFile): its launcher [launcher] (a path in it) and all it runs on,
 * showing the app's opening card from [splash] (a directory toolkit.ui.OpeningCard.writeSplash wrote) the moment it
 * starts, for the product [product] (its toolkit.files.Product id, which names its apps directory's property). Windows and Linux have a launcher for it (toolkit-single-native). On macOS the app is its bundle, one item as
 * Finder shows it: [directory] is copied to [program] (`<app>.app`) made to show the splash as it starts
 * (toolkit.packaging.MacSplash), and signed again. Each of [companions], another launcher of the directory (its path in
 * it), is written beside [program] as a program of its own that starts it from the directory [program] unpacks. A native
 * program's directory has its library as [launcher] on Windows (`ditto-ide.dll`, run in [program]'s own process:
 * toolkit-single-native, program.h), and its executable on Linux; on Windows [program] wears [icon] (a .ico file) where
 * given, else its launcher's icon. Given [home], a directory's name (`.acme`), [program] unpacks into `~/.acme/apps`
 * instead of beside itself, wherever it is, and cleans up there after its runs. A build with `-PsingleFileLevel=19` packs
 * [program] smallest, for a release: it takes some twenty times as long.
 */
fun Project.singleFileTask(name: String, directory: Provider<Directory>, launcher: String, program: Provider<RegularFile>, product: String, splash: Provider<Directory>? = null, companions: List<String> = emptyList(), icon: Provider<RegularFile>? = null, home: String? = null): TaskProvider<JavaExec> {
    val tool = packagingTool(this)
    val mac = Packaging.TARGET_OS.startsWith("Mac")
    return tasks.register(name, JavaExec::class.java) {
        description = "Writes the app directory as one program."
        group = "distribution"
        onlyIf("a Mac's bundle is one program already, and shows its card only given a splash") { !mac || splash != null }
        classpath = tool
        mainClass.set("toolkit.packaging.Cli")
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        inputs.dir(directory).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("directory")
        inputs.property("launcher", launcher)
        inputs.property("product", product)
        inputs.property("targetOs", Packaging.TARGET_OS)
        home?.let { inputs.property("home", it) }
        val level = providers.gradleProperty("singleFileLevel")
        inputs.property("level", level).optional(true)
        splash?.let { inputs.dir(it).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("splash") }
        icon?.let { inputs.file(it).withPathSensitivity(PathSensitivity.NONE).withPropertyName("icon") }
        if (mac) outputs.dir(program.map { it.asFile }) else outputs.file(program)
        // On macOS the app's other launchers are in its bundle.
        val beside = if (mac) emptyList() else companions
        inputs.property("companions", beside)
        for (companion in beside) outputs.file(program.map { it.asFile.resolveSibling(companion.substringAfterLast('/')) })
        argumentProviders += CommandLineArgumentProvider {
            listOf("single-file", directory.get().asFile.absolutePath, program.get().asFile.absolutePath, "--launcher", launcher, "--product", product) +
                (if (Packaging.TARGET_OS != System.getProperty("os.name")) listOf("--system", Packaging.targetPlatform()) else emptyList()) +
                (splash?.let { listOf("--splash", it.get().asFile.absolutePath) } ?: emptyList()) +
                (icon?.let { listOf("--icon", it.get().asFile.absolutePath) } ?: emptyList()) +
                (home?.let { listOf("--home", it) } ?: emptyList()) +
                (level.orNull?.let { listOf("--level", it) } ?: emptyList()) + beside.flatMap { listOf("--companion", it) }
        }
    }
}

/**
 * Registers [name], which signs a release of [program] (its id) of [version] for the program's own updates (docs/updates.md):
 * [files] has a directory for each system it is for (`windows-x64`, `linux-x64`, `macos-arm64`) with the one file of it, and
 * gets the release's manifest, `update.json`. The key is one of those the updater knows, or of [publicKeys] where the program names its own. It is in the
 * environment variable [key], and goes nowhere else (toolkit.packaging.ReleaseSigning).
 */
fun Project.signReleaseTask(name: String, program: String, version: Provider<String>, files: Provider<Directory>, publicKeys: List<String> = emptyList(), key: String = "RELEASE_KEY"): TaskProvider<JavaExec> {
    val tool = packagingTool(this)
    return tasks.register(name, JavaExec::class.java) {
        description = "Signs a release for the program's own updates."
        group = "distribution"
        classpath = tool
        mainClass.set("toolkit.packaging.Cli")
        // What is signed is never taken from an earlier run.
        outputs.upToDateWhen { false }
        argumentProviders += CommandLineArgumentProvider {
            val directory = files.get().asFile
            listOf("sign-release", directory.resolve("update.json").absolutePath, "--program", program, "--version", version.get()) +
                publicKeys.flatMap { listOf("--public", it) } +
                directory.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.map { system ->
                    val file = system.listFiles().orEmpty().singleOrNull() ?: throw org.gradle.api.GradleException("$system has more or less than one file")
                    "${system.name}=${file.absolutePath}"
                }
        }
        doFirst {
            val secret = System.getenv(key) ?: throw org.gradle.api.GradleException("the environment has no $key to sign the release with")
            (this as JavaExec).standardInput = secret.byteInputStream()
        }
    }
}

/**
 * Makes the toolkit's launcher (toolkit-single-native, front_posix.c) the Linux app directory [image]'s, once this task
 * has made it with jpackage: for each of the launchers [names], `bin/<name>` is the toolkit's, which starts the JVM
 * itself from the app's settings with a character set that writes every file name whatever the locale (Utf8Locale), and
 * jpackage's launcher and its library go, as jpackage's asks dpkg and rpm at every start whether a package installed it
 * (toolkit.packaging.LinuxFront). Nothing on other platforms.
 */
fun Exec.linuxFront(image: Provider<Directory>, vararg names: String) {
    if (!Packaging.TARGET_OS.startsWith("Linux")) return
    // A file collection, as a configuration cannot be kept in the configuration cache.
    val tool = project.files(packagingTool(project))
    inputs.files(tool).withPropertyName("linuxFrontTool")
    val launchers = names.toList()
    val java = buildJava()
    doLast {
        val process = ProcessBuilder(listOf(java, "-cp", tool.asPath, "toolkit.packaging.Cli", "linux-front", image.get().asFile.absolutePath) + launchers)
            .redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "the Linux front could not be put in place:\n$log" }
    }
}

/** The java command of the JVM the build runs on, which runs the packaging tool. */
private fun buildJava(): String =
    java.io.File(System.getProperty("java.home"), if (System.getProperty("os.name").startsWith("Windows")) "bin/java.exe" else "bin/java").absolutePath

/**
 * Packaging for an application module (`com.isycat.packaging`): registers `packageJars`, its jars as `installDist` lays
 * them out less other platforms' native libraries ([Packaging.otherPlatformNatives]), this platform's taken out of their
 * jars ([Packaging.unpackNativeJars]), in `build/package-jars`, for jpackage to package, with the notices of those that
 * others made (`thirdPartyNotices`, [ThirdPartyNotices]).
 */
class PackagingPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.plugins.withId("application") {
            sharedJarNames(project)
            val install = project.tasks.named("installDist", Sync::class.java)
            val notices = project.thirdPartyNotices("thirdPartyNotices", project.files(install.map { it.destinationDir.resolve("lib") }).asFileTree.matching { exclude(Packaging.otherPlatformNatives()) })
            project.tasks.register("packageJars", Sync::class.java) {
                description = "Gathers the application's jars for the platform it is packaged on, and their notices."
                dependsOn(install)
                // The system it is made for: a package for another system (-Dditto.package.os) is another result.
                inputs.property("targetOs", Packaging.TARGET_OS)
                from(install.map { it.destinationDir.resolve("lib") }) { exclude(Packaging.otherPlatformNatives()) }
                from(notices)
                into(project.layout.buildDirectory.dir("package-jars"))
                doLast { Packaging.unpackNativeJars(destinationDir) }
            }
        }
    }
}

/**
 * Gives each runtime jar whose file name another one shares a name of its own, its group's before it, in the
 * application's distributions and start scripts alike: two libraries may ship jars of one name (Compose 1.13's
 * org.jetbrains.compose.runtime libraries, published beside AndroidX's own of the same names and versions), and one
 * directory holds both. The start scripts name the jars as `runtimeJars` lays them out.
 */
private fun sharedJarNames(project: Project) {
    val runtime = project.configurations.named("runtimeClasspath")
    val artifacts = runtime.flatMap { it.incoming.artifacts.resolvedArtifacts }
    val names: Provider<Map<String, String>> = artifacts.map { resolved ->
        val shared = resolved.groupBy { it.file.name }.filterValues { it.size > 1 }.values.flatten()
        shared.associate { artifact ->
            val owner = when (val id = artifact.id.componentIdentifier) {
                is org.gradle.api.artifacts.component.ModuleComponentIdentifier -> id.group
                is org.gradle.api.artifacts.component.ProjectComponentIdentifier -> id.projectPath.trim(':').replace(':', '.')
                else -> id.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            }
            artifact.file.path to "$owner-${artifact.file.name}"
        }
    }
    val jars = project.tasks.register("runtimeJars", Sync::class.java) {
        description = "Lays out the application's runtime jars as its distributions do, each under its own name."
        from(runtime)
        into(project.layout.buildDirectory.dir("runtime-jars"))
        eachFile { names.get()[file.path]?.let { name = it } }
    }
    project.extensions.getByType(org.gradle.api.distribution.DistributionContainer::class.java).named("main") {
        contents { eachFile { names.get()[file.path]?.let { name = it } } }
    }
    project.tasks.named("startScripts", org.gradle.jvm.application.tasks.CreateStartScripts::class.java) {
        val directory = jars.map { it.destinationDir }
        val laidOut = artifacts.zip(names) { resolved, renamed -> resolved.map { renamed[it.file.path] ?: it.file.name } }
        classpath = project.files(project.tasks.named("jar")) +
            project.files(directory.zip(laidOut) { dir, files -> files.map { dir.resolve(it) } }).builtBy(jars)
    }
}

/**
 * Registers [name], which writes THIRD-PARTY-NOTICES.txt for the libraries [jars] holds (jars, Kotlin libraries, native
 * libraries) from the repository's third-party registry (`third-party/third-party.txt`, [ThirdPartyNotices]) into
 * `build/<name>`: a library the registry does not cover and that is neither a project of this build's nor one of the
 * maker's own libraries (group com.isycat: the editor-module host and its toolkit) fails it.
 */
fun Project.thirdPartyNotices(name: String, jars: Any): TaskProvider<ThirdPartyNotices> = tasks.register(name, ThirdPartyNotices::class.java) {
    description = "Writes the notices of the third-party software the image ships (third-party/third-party.txt)."
    val repository = rootProject.layout.projectDirectory
    libraries.from(jars)
    registry.set(repository.file("third-party/third-party.txt"))
    licences.set(repository.dir("third-party/licenses"))
    root.set(repository)
    own.set(rootProject.allprojects.map { it.name } + Packaging.OWN_MODULES)
    ownLibraries.set(Packaging.OWN_MODULES.filter { rootProject.findProject(":$it") == null && rootProject.allprojects.none { p -> p.name.startsWith("$it-") } })
    product.convention(rootProject.name)
    ownLicence.convention("isycat")
    output.set(layout.buildDirectory.file("$name/THIRD-PARTY-NOTICES.txt"))
}

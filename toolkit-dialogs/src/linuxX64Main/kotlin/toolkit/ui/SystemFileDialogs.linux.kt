@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import toolkit.ui.gio.*
import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import toolkit.files.FilePath

/**
 * The desktop's own file dialogs on Linux, xdg-desktop-portal's FileChooser (GNOME's, KDE's and the others'), asked
 * over D-Bus with GLib's client, as sandboxed and desktop programs ask them. Each waits on an IO thread for the
 * person's answer while the program's window keeps drawing; the dialog is modal to [parent].
 */
actual object SystemFileDialogs : FileDialogs {
    /** The window the dialogs belong to, as the portal names one: `x11:<id in hexadecimal>`; empty for none. */
    var parent: String = ""

    private var requests = 0

    /** GLib, loaded by the first dialog; false where the system lacks it. */
    internal val ready: Boolean by lazy { toolkit_gio_load() != 0 }

    /** A file to open; the portal knows no project, so [within] is not kept to. */
    actual override suspend fun openFile(title: String, start: FilePath?, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        ask("OpenFile", title) { options ->
            start?.let { add(options, "current_folder", g_variant_new_bytestring(it.text)) }
            filters(patterns, description)?.let { add(options, "filters", it) }
        }.firstOrNull()

    actual override suspend fun openFiles(title: String, start: FilePath?): List<FilePath> =
        ask("OpenFile", title) { options ->
            add(options, "multiple", g_variant_new_boolean(1))
            start?.let { add(options, "current_folder", g_variant_new_bytestring(it.text)) }
        }

    actual override suspend fun saveFile(title: String, suggested: FilePath, patterns: List<String>, description: String, within: FileScope?): FilePath? =
        ask("SaveFile", title) { options -> saveOptions(options, suggested, patterns, description) }.firstOrNull()

    internal fun saveOptions(options: CPointer<GVariantBuilder>, suggested: FilePath, patterns: List<String>, description: String) {
        suggested.parent?.let { add(options, "current_folder", g_variant_new_bytestring(it.text)) }
        add(options, "current_name", g_variant_new_string(suggested.name))
        filters(patterns, description)?.let { add(options, "filters", it) }
    }

    actual override suspend fun chooseDirectory(title: String, start: FilePath?): FilePath? =
        ask("OpenFile", title) { options ->
            add(options, "directory", g_variant_new_boolean(1))
            start?.let { add(options, "current_folder", g_variant_new_bytestring(it.text)) }
        }.firstOrNull()

    private fun add(options: CPointer<GVariantBuilder>, key: String, value: CPointer<GVariant>?) {
        toolkit_gio_option(options, key, value)
    }

    /** The portal's filter list, `a(sa(us))`: one filter of [patterns] as globs (kind 0), none where one is `*`. */
    private fun filters(patterns: List<String>, description: String): CPointer<GVariant>? = memScoped {
        if (patterns.isEmpty() || patterns.any { it == "*" || it == "*.*" }) return null
        val globs = patterns.joinToString(", ") { "(uint32 0, ${quoted(it)})" }
        g_variant_parse(variantType("a(sa(us))"), "[(${quoted(description)}, [$globs])]", null, null, null)
    }

    private fun quoted(text: String) = "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'"

    /** What the portal is asked, `(ssa{sv})`: the window, [title] and the options, [fill]'s after those of every dialog. */
    internal fun request(title: String, token: String, fill: (CPointer<GVariantBuilder>) -> Unit): CPointer<GVariant>? = memScoped {
        val options = alloc<GVariantBuilder>()
        g_variant_builder_init(options.ptr, variantType("a{sv}"))
        add(options.ptr, "handle_token", g_variant_new_string(token))
        add(options.ptr, "modal", g_variant_new_boolean(1))
        fill(options.ptr)
        toolkit_gio_request(parent, title, g_variant_builder_end(options.ptr))
    }

    private suspend fun ask(method: String, title: String, options: (CPointer<GVariantBuilder>) -> Unit): List<FilePath> =
        withContext(Dispatchers.IO) { askHere(method, title, options) }

    private fun askHere(method: String, title: String, fill: (CPointer<GVariantBuilder>) -> Unit): List<FilePath> = memScoped {
        if (!ready) return@memScoped failed("GLib's D-Bus client (libgio-2.0.so.0) is not on this system", null)
        // The answer comes as a signal, delivered on the main context this thread runs, which only it iterates.
        val context = g_main_context_new()
        g_main_context_push_thread_default(context)
        val error = alloc<CPointerVar<GError>>()
        val answer = Answer()
        val answerRef = StableRef.create(answer)
        var connection: CPointer<GDBusConnection>? = null
        var subscription = 0u
        try {
            connection = g_bus_get_sync(SESSION_BUS, null, error.ptr) ?: return@memScoped failed("no D-Bus session", error.value)
            val sender = g_dbus_connection_get_unique_name(connection)!!.toKString().removePrefix(":").replace('.', '_')
            val token = "ditto${++requests}"
            // Subscribed before asking, on the path the portal will answer on, so no answer comes before it is heard.
            subscription = g_dbus_connection_signal_subscribe(
                connection, "org.freedesktop.portal.Desktop", "org.freedesktop.portal.Request", "Response",
                "/org/freedesktop/portal/desktop/request/$sender/$token", null, NO_FLAGS,
                staticCFunction(::heard), answerRef.asCPointer(), null,
            )
            val parameters = request(title, token, fill)
            val reply = g_dbus_connection_call_sync(
                connection, "org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop",
                "org.freedesktop.portal.FileChooser", method, parameters, variantType("(o)"), NO_FLAGS,
                Int.MAX_VALUE, null, error.ptr,
            ) ?: return@memScoped failed("xdg-desktop-portal's FileChooser did not answer", error.value)
            g_variant_unref(reply)
            while (!answer.came) g_main_context_iteration(context, 1)
            answer.paths
        } finally {
            if (connection != null) {
                if (subscription != 0u) g_dbus_connection_signal_unsubscribe(connection, subscription)
                g_object_unref(connection)
            }
            answerRef.dispose()
            g_main_context_pop_thread_default(context)
            g_main_context_unref(context)
        }
    }

    private fun failed(what: String, error: CPointer<GError>?): List<FilePath> {
        val detail = error?.pointed?.message?.toKString()
        platform.posix.fprintf(platform.posix.stderr, "%s\n", "File dialog: $what${detail?.let { ": $it" }.orEmpty()}")
        error?.let { g_error_free(it) }
        return emptyList()
    }
}

/**
 * [text] as GLib's type of a value, for as long as this scope lasts. A type is its text (`G_VARIANT_TYPE`), so
 * `g_variant_type_checked_` given a Kotlin string would answer with a copy already freed.
 */
private fun MemScope.variantType(text: String): CPointer<GVariantType> = text.cstr.ptr.reinterpret()

/** GLib's G_BUS_TYPE_SESSION, and its flags' none. */
private const val SESSION_BUS = 2
private const val NO_FLAGS = 0

/** The portal's Response: whether it came, and the paths chosen, none if the person chose none. */
private class Answer {
    var came = false
    val paths = ArrayList<FilePath>()
}

/** Hears the portal's Response. */
private fun heard(
    connection: CPointer<GDBusConnection>?, sender: CPointer<ByteVar>?, path: CPointer<ByteVar>?, face: CPointer<ByteVar>?,
    signal: CPointer<ByteVar>?, parameters: CPointer<GVariant>?, data: COpaquePointer?,
) {
    val answer = data!!.asStableRef<Answer>().get()
    answer.came = true
    answer.paths += chosenPaths(parameters)
}

/** The files in the portal's `Response (u response, a{sv} results)`: 0 is chosen; its `uris` are file URIs. */
internal fun chosenPaths(parameters: CPointer<GVariant>?): List<FilePath> = memScoped {
    val response = g_variant_get_child_value(parameters, 0u)
    val chosen = g_variant_get_uint32(response) == 0u
    g_variant_unref(response)
    if (!chosen) return emptyList()
    val results = g_variant_get_child_value(parameters, 1u)
    val uris = g_variant_lookup_value(results, "uris", variantType("as"))
    g_variant_unref(results)
    if (uris == null) return emptyList()
    val paths = ArrayList<FilePath>()
    val list = g_variant_get_strv(uris, null)
    if (list != null) {
        var i = 0
        while (true) {
            val uri = list[i++] ?: break
            val file = g_filename_from_uri(uri.toKString(), null, null) ?: continue
            paths += FilePath.of(file.toKString())
            g_free(file)
        }
    }
    g_free(list)
    g_variant_unref(uris)
    paths
}

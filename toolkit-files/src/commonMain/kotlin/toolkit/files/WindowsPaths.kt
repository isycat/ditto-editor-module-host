package toolkit.files

/**
 * Whether paths are Windows' here: a network share (`\\server\share`) is a root, and two paths that differ only in
 * the case of their letters are one, as Windows itself takes them.
 */
internal expect val windowsPaths: Boolean

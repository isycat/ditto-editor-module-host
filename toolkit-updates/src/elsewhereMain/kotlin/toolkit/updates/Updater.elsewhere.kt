package toolkit.updates

/** A page is what its server has, and a phone's programs come from its store. */
internal actual fun machineOf(config: UpdaterConfig, program: String, version: String?, log: (String) -> Unit): Machine? = null

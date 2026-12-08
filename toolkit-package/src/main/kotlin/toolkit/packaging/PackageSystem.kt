package toolkit.packaging

/** A system an app is packaged for, as the toolkit's native directories (`toolkit/<library>/native/<id>`) name it. */
enum class PackageSystem(val id: String, val label: String) {
    WINDOWS("windows-x86_64", "Windows"),
    LINUX("linux-x86_64", "Linux"),
    MAC("macos-aarch64", "macOS (Apple silicon)"),
    MAC_INTEL("macos-x86_64", "macOS (Intel)");

    companion object {
        /** The system this process runs on, or null where apps are not packaged. */
        fun host(): PackageSystem? {
            val os = System.getProperty("os.name").orEmpty()
            val arm = System.getProperty("os.arch") in setOf("aarch64", "arm64")
            return when {
                os.startsWith("Windows") && !arm -> WINDOWS
                os.startsWith("Linux") && !arm -> LINUX
                os.startsWith("Mac") -> if (arm) MAC else MAC_INTEL
                else -> null
            }
        }

        /** The system [id] names (`windows-x86_64`), or null. */
        fun of(id: String): PackageSystem? = entries.firstOrNull { it.id == id }
    }
}

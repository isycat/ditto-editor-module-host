package toolkit.files

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
internal actual val windowsPaths: Boolean = Platform.osFamily == OsFamily.WINDOWS

package toolkit.ui

/**
 * The desktop's, which toolkit-ui gives as a service (DesktopWidgetsTest sees that it is found); [InWindow] where
 * toolkit-ui is not on the class path, as for the widgets' own tests.
 */
internal actual val platformWidgets: WidgetPlatform by lazy {
    java.util.ServiceLoader.load(WidgetPlatform::class.java, WidgetPlatform::class.java.classLoader).firstOrNull() ?: InWindow
}

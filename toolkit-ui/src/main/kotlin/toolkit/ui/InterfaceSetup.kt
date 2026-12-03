package toolkit.ui

/** How the programs (the editor, its apps, the IDE) set Compose and AWT up, before any window is made. */
object InterfaceSetup {
    fun prepare() {
        System.setProperty("sun.awt.noerasebackground", "true")
        // AWT cuts no holes in the interface's own window for heavyweight components over it: a hole showed the window's
        // unpainted white.
        System.setProperty("sun.awt.disableMixing", "true")
        // Compose draws through OpenGL: through Direct3D, Skia crashed natively as each popup window made its swap chain
        // (on Windows 11 with an RTX 4080 beside virtual display adapters), so opening any menu ended the editor.
        if (System.getProperty("skiko.renderApi") == null) System.setProperty("skiko.renderApi", "OPENGL")
        // AWT paints without Java2D's Direct3D pipeline: with it, the driver reset a GPU context (nvlddmkm 153) each time
        // Play swapped the views' Vulkan swapchains on the showcase; without it, the same swap faulted nothing.
        System.setProperty("sun.java2d.d3d", "false")
        // Off the screen, no window takes the focus from whoever is typing on the machine, nor shows.
        OffScreen.install()
    }
}

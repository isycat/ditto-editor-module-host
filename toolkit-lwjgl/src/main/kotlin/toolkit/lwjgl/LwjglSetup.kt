package toolkit.lwjgl

import org.lwjgl.system.Configuration

/**
 * LWJGL configuration that must be in place before any thread first touches LWJGL, as LWJGL reads it once, at that
 * first use: whatever uses LWJGL calls [ensure] first, the GPU, sound, the editor's file dialogs and window frames, and
 * saves ([toolkit.files.AtomicFiles]), whichever of them comes first.
 */
object LwjglSetup {
    init {
        // LWJGL's per-thread stack defaults to 64 KiB; enumerating the extensions of every device on instance
        // creation needs more. A size the application set explicitly wins.
        if (System.getProperty("org.lwjgl.system.stackSize") == null) Configuration.STACK_SIZE.set(STACK_KIB)
    }

    /** Runs the configuration once; call before using LWJGL. */
    fun ensure() = Unit

    private const val STACK_KIB = 512
}

package toolkit.lwjgl;

import java.lang.invoke.MethodHandles;

import org.lwjgl.system.APIUtil;
import org.lwjgl.system.Callback;
import org.lwjgl.system.CallbackI;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libffi.FFICIF;
import org.lwjgl.system.libffi.LibFFI;

/**
 * What libffi runs for a closure, its FFI_CLOSURE_FUN: {@code void (*)(ffi_cif *cif, void *ret, void **args, void *data)}.
 * A callback of LWJGL's in both forms it has had. LWJGL 3.3 asks a callback for {@link #getCallInterface}; LWJGL 3.4 asks
 * for {@link #getDescriptor}, and on Java 25 makes the callback itself with Java's foreign function API, from the one
 * method declared here, once for the interface: so it has to have one shape, and every other shape is a libffi closure
 * that runs it ({@code NativeClosure}).
 *
 * <p>Compiled against LWJGL 3.4 (this source set), whose {@code Callback.Descriptor} LWJGL 3.3 does not have. Under 3.3
 * nothing loads {@link Shape34}, so nothing misses it.</p>
 */
@FunctionalInterface
interface ClosureFunction extends CallbackI {
    void invoke(long cif, long result, long arguments, long data);

    /** LWJGL 3.3's question, which 3.4's CallbackI no longer declares. */
    @SuppressWarnings("unused")
    default FFICIF getCallInterface() {
        return Shape.CIF;
    }

    @Override
    default Callback.Descriptor getDescriptor() {
        return Shape34.DESCRIPTOR;
    }

    @Override
    default void callback(long ret, long args) {
        invoke(
            MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(args)),
            MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(args + POINTER_SIZE)),
            MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(args + 2L * POINTER_SIZE)),
            MemoryUtil.memGetAddress(MemoryUtil.memGetAddress(args + 3L * POINTER_SIZE))
        );
    }

    /** The function's shape, as libffi describes it: kept for as long as the program runs. */
    final class Shape {
        static final FFICIF CIF = APIUtil.apiCreateCIF(
            LibFFI.FFI_DEFAULT_ABI, LibFFI.ffi_type_void,
            LibFFI.ffi_type_pointer, LibFFI.ffi_type_pointer, LibFFI.ffi_type_pointer, LibFFI.ffi_type_pointer
        );

        private Shape() {
        }
    }

    /** The same, as LWJGL 3.4 takes it. */
    final class Shape34 {
        static final Callback.Descriptor DESCRIPTOR = new Callback.Descriptor(ClosureFunction.class, MethodHandles.lookup(), Shape.CIF);

        private Shape34() {
        }
    }
}

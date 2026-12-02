package dev.expertbridge.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Iris is optional on both loaders. Its public API also observes in-game pack toggles. */
final class ShaderPackPipeline {
    private static final MethodHandle ACTIVE = iris();
    private ShaderPackPipeline() {}

    private static MethodHandle iris() {
        try {
            var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            var lookup=MethodHandles.publicLookup();
            var instance=lookup.findStatic(api,"getInstance",MethodType.methodType(api)).invoke();
            return lookup.findVirtual(api,"isShaderPackInUse",MethodType.methodType(boolean.class)).bindTo(instance);
        } catch(ReflectiveOperationException | LinkageError unavailable) {
            return null;
        } catch(Throwable unavailable) {
            if(unavailable instanceof VirtualMachineError fatal) throw fatal;
            return null;
        }
    }

    static boolean active() {
        if(ACTIVE==null) return false;
        try { return (boolean)ACTIVE.invokeExact(); }
        catch(Throwable unavailable) {
            if(unavailable instanceof VirtualMachineError fatal) throw fatal;
            return false;
        }
    }
}

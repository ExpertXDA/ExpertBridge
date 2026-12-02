package dev.expertbridge.client;

import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import static org.junit.jupiter.api.Assertions.*;

/** Inspect both compiled production paths without bootstrapping Minecraft or an OpenGL window. */
class RemoteUiWidgetFocusTest {
    @Test void styledWidgetSyncUsesTheTestedNullSafeRetention() throws IOException {
        checkSync("syncStyledWidgets");
    }
    @Test void sceneOverlayWidgetSyncUsesTheTestedNullSafeRetention() throws IOException {
        checkSync("syncOverlayWidgets");
    }
    private static void checkSync(String method) throws IOException {
        List<String> calls = new ArrayList<>();
        try (var in = RemoteUiWidgetFocusTest.class.getResourceAsStream("/dev/expertbridge/client/RemoteUiScreen.class")) {
            assertNotNull(in);
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    if (!name.equals(method)) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode, String owner, String name,
                                String descriptor, boolean isInterface) {
                            calls.add(owner + "." + name);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assertEquals(1, Collections.frequency(calls, "dev/expertbridge/core/UiWidgetFocus.retain"), method);
        assertFalse(calls.contains("java/util/List.contains"), method + " must not call immutable contains(null)");
        assertEquals(1, calls.stream().filter(c -> c.endsWith(".setFocused")).count(), method);
        assertTrue(calls.stream().anyMatch(c -> c.endsWith(".clearWidgets")), method);
        assertTrue(calls.stream().anyMatch(c -> c.endsWith(".addWidget")), method);
    }
}

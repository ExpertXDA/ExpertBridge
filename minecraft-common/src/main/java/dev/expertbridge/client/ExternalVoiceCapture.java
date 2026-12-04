package dev.expertbridge.client;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;

/** Pauses an installed provider's microphone while a native Bridge publisher owns capture. */
final class ExternalVoiceCapture {
    private record SvcLease(Object client, Object connection, Thread stoppedThread) { }
    interface Handoff {
        boolean pause();
        void resume();
    }

    private static final String SVC = "de.maxhenkel.voicechat.voice.client.ClientManager";
    private static final String PLASMO = "su.plo.voice.client.ModVoiceClient";
    private Class<?> svc;
    private Handoff plasmo;
    private boolean resolved;
    private boolean failed;
    private SvcLease svcLease;

    boolean pause() {
        if (failed) return false;
        try {
            if (!resolved) {
                svc = installed(SVC);
                if (installed(PLASMO) != null) plasmo = PlasmoCaptureHandoff.register();
                resolved = true;
            }
            boolean svcReady = pauseSvc();
            boolean plasmoReady = plasmo == null || plasmo.pause();
            return svcReady && plasmoReady;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            failed = true;
            LogUtils.getLogger().warn("ExpertBridge could not pause an external microphone", failure);
            return false;
        }
    }

    private boolean pauseSvc() throws ReflectiveOperationException {
        if (svc == null) return true;
        var client = svc.getMethod("getClient").invoke(null);
        if (client == null) return svcStopped();
        var connection = call(client, "getConnection");
        if (connection == null) return svcStopped();
        var thread = (Thread) call(client, "getMicThread");
        if (thread != null) {
            if (!svcStopped()) return false;
            svcLease = new SvcLease(client, connection, thread);
            call(client, "closeMicThread");
        }
        return svcStopped();
    }

    private boolean svcStopped() {
        return svcLease == null || !svcLease.stoppedThread().isAlive();
    }

    void resume() {
        failed = false;
        try {
            resumeSvc();
        } catch (ReflectiveOperationException | LinkageError failure) {
            svcLease = null;
            LogUtils.getLogger().warn("ExpertBridge could not resume Simple Voice Chat capture", failure);
        }
        if (plasmo != null) plasmo.resume();
    }

    private void resumeSvc() throws ReflectiveOperationException {
        var lease = svcLease;
        if (lease == null || lease.stoppedThread().isAlive()) return;
        svcLease = null;
        if (svc.getMethod("getClient").invoke(null) != lease.client()) return;
        Method connection = lease.client().getClass().getMethod("getConnection");
        if (connection.invoke(lease.client()) != lease.connection() || call(lease.client(), "getMicThread") != null) return;
        lease.client().getClass().getMethod("onVoiceChatConnected", connection.getReturnType())
                .invoke(lease.client(), lease.connection());
    }

    private static Object call(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    private static Class<?> installed(String name) {
        try {
            return Class.forName(name, false, ExternalVoiceCapture.class.getClassLoader());
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }
}

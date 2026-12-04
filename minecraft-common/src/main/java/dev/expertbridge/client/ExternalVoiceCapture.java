package dev.expertbridge.client;

import com.mojang.logging.LogUtils;
import dev.expertbridge.api.Multimedia.Provider;
import java.lang.reflect.Method;

/** Hands capture between the installed clients for the current managed audio route. */
final class ExternalVoiceCapture {
    private record SvcLease(Object client, Object connection, Thread stoppedThread) { }
    interface Handoff {
        boolean pause();
        void resume();
    }

    private static final String SVC = "de.maxhenkel.voicechat.voice.client.ClientManager";
    private static final String PLASMO = "su.plo.voice.client.ModVoiceClient";
    private Class<?> svc;
    private boolean hasPlasmo;
    private Handoff plasmo;
    private boolean resolved;
    private boolean failed;
    private Provider selected;
    private SvcLease svcLease;

    boolean select(Provider provider, boolean nativeReleased) {
        if (selected != provider) {
            selected = provider;
            failed = false;
        }
        if (provider == null) {
            if (nativeReleased) {
                resumeSvcIfPaused();
                if (plasmo != null) plasmo.resume();
            }
            return true;
        }
        if (failed) return false;
        try {
            if (!resolved) {
                svc = installed(SVC);
                hasPlasmo = installed(PLASMO) != null;
                resolved = true;
            }
            boolean svcReady = provider == Provider.SIMPLE_VOICE_CHAT || pauseSvc();
            boolean plasmoReady = provider == Provider.PLASMO_VOICE || pausePlasmo();
            if (!svcReady || !plasmoReady) return false;
            if (nativeReleased) {
                if (provider == Provider.SIMPLE_VOICE_CHAT) resumeSvcIfPaused();
                if (provider == Provider.PLASMO_VOICE && plasmo != null) plasmo.resume();
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            failed = true;
            LogUtils.getLogger().warn("ExpertBridge could not pause an external microphone", failure);
            return false;
        }
    }

    private boolean pausePlasmo() {
        if (!hasPlasmo) return true;
        if (plasmo == null) plasmo = PlasmoCaptureHandoff.register();
        return plasmo.pause();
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

    private void resumeSvcIfPaused() {
        try {
            resumeSvc();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            svcLease = null;
            LogUtils.getLogger().warn("ExpertBridge could not resume Simple Voice Chat capture", failure);
        }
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

package dev.expertbridge.client;

import com.mojang.logging.LogUtils;
import java.util.concurrent.RejectedExecutionException;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.capture.AudioCapture;
import su.plo.voice.api.client.audio.device.InputDevice;
import su.plo.voice.api.client.connection.ServerConnection;
import su.plo.voice.api.client.event.audio.capture.AudioCaptureInitializeEvent;
import su.plo.voice.api.client.event.audio.capture.AudioCaptureStartEvent;
import su.plo.voice.api.client.event.audio.device.DevicePreOpenEvent;
import su.plo.voice.api.event.EventPriority;

/** Controls Plasmo's automatic reopen through its client capture lifecycle. */
@Addon(id = "expertbridge_capture", name = "ExpertBridge capture", version = "4.0", authors = {"ExpertX_DA"})
final class PlasmoCaptureHandoff implements AddonInitializer, ExternalVoiceCapture.Handoff {
    private record Lease(AudioCapture capture, ServerConnection connection) { }

    @InjectPlasmoVoice private PlasmoVoiceClient injected;
    private volatile PlasmoVoiceClient client;
    private volatile Lease lease;
    private boolean stopping;

    static ExternalVoiceCapture.Handoff register() {
        var addon = new PlasmoCaptureHandoff();
        PlasmoVoiceClient.getAddonsLoader().load(addon);
        return addon;
    }

    @Override public void onAddonInitialize() {
        var events = injected.getEventBus();
        events.register(this, AudioCaptureInitializeEvent.class, EventPriority.HIGHEST, event -> {
            if (blocked(event.getCapture())) event.setCancelled(true);
        });
        events.register(this, AudioCaptureStartEvent.class, EventPriority.HIGHEST, event -> {
            if (blocked(event.getCapture())) event.setCancelled(true);
        });
        events.register(this, DevicePreOpenEvent.class, EventPriority.HIGHEST, event -> {
            var held = lease;
            if (held != null && event.getDevice() instanceof InputDevice && blocked(held.capture()))
                event.setCancelled(true);
        });
        client = injected;
    }

    private boolean blocked(AudioCapture capture) {
        var current = client;
        var held = lease;
        return current != null && held != null && capture == held.capture()
                && current.getServerConnection().orElse(null) == held.connection();
    }

    @Override public boolean pause() {
        var current = client;
        if (current == null) return false;
        var connection = current.getServerConnection().orElse(null);
        if (connection == null) return true;
        var capture = current.getAudioCapture();
        if (lease == null || lease.capture() != capture || lease.connection() != connection) {
            lease = new Lease(capture, connection);
            stopping = false;
        }
        if (!capture.isActive()) {
            stopping = false;
            var device = capture.getDevice().orElse(null);
            if (device != null && device.isOpen()) device.close();
            return device == null || !device.isOpen();
        }
        if (!stopping) {
            capture.stop();
            stopping = true;
        }
        return false;
    }

    @Override public void resume() {
        var held = lease;
        var current = client;
        lease = null;
        stopping = false;
        if (held == null || current == null) return;
        try {
            current.getBackgroundExecutor().execute(() -> restore(current, held));
        } catch (RejectedExecutionException shuttingDown) {
            if (current.getServerConnection().orElse(null) == held.connection())
                LogUtils.getLogger().warn("ExpertBridge could not schedule Plasmo Voice capture restoration", shuttingDown);
        }
    }

    private void restore(PlasmoVoiceClient current, Lease held) {
        if (client != current || current.getAudioCapture() != held.capture() || lease != null
                || current.getServerConnection().orElse(null) != held.connection() || held.capture().isActive()) return;
        current.getServerInfo().ifPresent(info -> {
            try {
                held.capture().initialize(info);
                if (!held.capture().isActive() && lease == null && current.getServerConnection().orElse(null) == held.connection())
                    held.capture().start();
            } catch (RuntimeException | LinkageError failure) {
                LogUtils.getLogger().warn("ExpertBridge could not resume Plasmo Voice capture", failure);
            }
        });
    }

    @Override public void onAddonShutdown() {
        client = null;
        resume();
        injected.getEventBus().unregister(this);
    }
}

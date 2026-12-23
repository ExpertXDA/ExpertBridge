package dev.expertbridge.client;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Uses Windows Graphics Capture when the local FFmpeg can feed the selected surface to NVENC. */
final class WindowsGraphicsVideo {
    private WindowsGraphicsVideo() { }

    static long monitor(Rectangle bounds) {
        long[] matched = { 0 };
        User32.INSTANCE.EnumDisplayMonitors(null, null, (monitor, context, rect, ignored) -> {
            if (rect.left != bounds.x || rect.top != bounds.y
                    || rect.right != bounds.x + bounds.width || rect.bottom != bounds.y + bounds.height) return 1;
            matched[0] = Pointer.nativeValue(monitor.getPointer());
            return 0;
        }, null);
        return matched[0];
    }

    static void capture(VideoCapture.Session session, VideoCapture.CaptureMode mode, String target,
                        long handle, int width, int height,
                        BooleanSupplier stillSelected) throws InterruptedException {
        if (handle == 0 || !mode.active(session) || !stillSelected.getAsBoolean()) return;
        var size = LiveVideoCodec.captureSize(width, height, mode.quality());
        if (size.width() < 64 || size.height() < 32) return;
        for (int attempt = 0; attempt < 2; attempt++) {
            if (!mode.active(session) || !stillSelected.getAsBoolean()) return;
            boolean started = false;
            Process process = null;
            try (var codec = LiveVideoCodec.graphicsCapture(target, handle, size, mode.quality())) {
                process = codec.process();
                if (!session.attach(process)) return;
                byte[] lastFrame = null;
                while (mode.active(session) && stillSelected.getAsBoolean()) {
                    byte[] frame = codec.nextCaptureFrame(started);
                    if (!mode.active(session) || !stillSelected.getAsBoolean()) break;
                    if (frame == null) {
                        // Keep the last image visible on receivers without encoding unchanged pixels.
                        session.encodedFrame(lastFrame, mode.quality());
                        continue;
                    }
                    if (!started) {
                        LiveVideoCodec.report("Capturing with Windows Graphics Capture");
                        started = true;
                    }
                    lastFrame = frame;
                    session.encodedFrame(frame, mode.quality());
                }
                if (started && session.active() && stillSelected.getAsBoolean()) codec.finishGraphicsCapture();
                return;
            } catch (IOException | RuntimeException unavailable) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if (!mode.active(session) || !stillSelected.getAsBoolean()) return;
                var cause = unavailable.getCause() == null ? unavailable : unavailable.getCause();
                if (attempt > 0) {
                    LiveVideoCodec.report("Windows Graphics Capture unavailable (" + cause + "), using local capture");
                    return;
                }
                String phase = started ? "stream stalled" : "startup failed";
                LiveVideoCodec.report("Windows Graphics Capture " + phase + " (" + cause + "), retrying");
            } finally {
                // Wait for the outgoing capture process to release its graphics session before reopening the source.
                if (process != null && process.isAlive()) process.waitFor(750, TimeUnit.MILLISECONDS);
            }
            Thread.sleep(150);
        }
    }
}

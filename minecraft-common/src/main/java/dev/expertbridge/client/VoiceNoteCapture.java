package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Records a bounded voice note from the selected microphone. */
final class VoiceNoteCapture {
    private static final int HEADER_BYTES = 44;
    private static final int FRAME_LIMIT = 500;
    private final int frames;
    private final VoiceInput.Settings settings;
    private volatile boolean finished;

    VoiceNoteCapture(int limit, VoiceInput.Settings settings) {
        frames = Math.min(FRAME_LIMIT, (limit - HEADER_BYTES) / VoiceInput.FRAME_BYTES);
        this.settings = settings;
    }

    void finish() { finished = true; }

    UiImageTransfer.Selection record() throws Exception {
        if (finished || frames < 1) return null;
        var samples = new ByteArrayOutputStream(frames * VoiceInput.FRAME_BYTES);
        try (var microphone = VoiceInput.open(settings.device())) {
            for (int i = 0; i < frames && !finished && !Thread.currentThread().isInterrupted(); i++) {
                byte[] frame = microphone.next();
                if (frame == null) break;
                VoiceInput.amplify(frame, settings.gain());
                samples.writeBytes(frame);
            }
        }
        if (samples.size() == 0 || Thread.currentThread().isInterrupted()) return null;
        return new UiImageTransfer.Selection(wav(samples.toByteArray()), MediaView.Format.WAV, null);
    }

    static byte[] wav(byte[] samples) {
        return ByteBuffer.allocate(HEADER_BYTES + samples.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46464952).putInt(samples.length + 36).putInt(0x45564157)
                .putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16)
                .putInt(0x61746164).putInt(samples.length).put(samples).array();
    }
}

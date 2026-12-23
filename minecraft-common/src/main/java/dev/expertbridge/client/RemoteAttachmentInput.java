package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.expertbridge.api.AttachmentInput;
import dev.expertbridge.api.MediaView;
import dev.expertbridge.api.UiPresentation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.lwjgl.glfw.GLFW.*;

final class RemoteAttachmentInput extends AbstractWidget {
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> Thread.ofPlatform().name("ExpertBridge attachment worker").daemon().unstarted(task));
    static { WORKERS.allowCoreThreadTimeOut(true); }

    static final class State {
        private AttachmentInput lease;
        private final Identifier textureId = Identifier.fromNamespaceAndPath("expertbridge", "ui_attachment/" + UUID.randomUUID());
        private Future<UiImageTransfer.Selection> choosing;
        private VoiceNoteCapture recording;
        private Future<String> uploading;
        private Future<?> listening;
        private boolean playbackFailed;
        private RemoteMediaView.VoiceNote voicePreview;
        private volatile int playhead;
        private UiImageTransfer.Selection selection;
        private boolean textureInstalled, failed;
        private int previewWidth, previewHeight;
        private String receipt;
        private final AtomicInteger progress = new AtomicInteger();

        void configure(AttachmentInput value) {
            if (!value.equals(lease)) clear();
            lease = value;
        }

        boolean expired() { return lease.expiresAtMillis() <= System.currentTimeMillis(); }

        void pick(Callable<byte[]> userInput) {
            AttachmentInput input = lease;
            pickSelection(() -> {
                byte[] data = userInput.call();
                return data == null ? null : UiImageTransfer.inspect(data, input);
            });
        }

        void pickFile(Callable<Path> userInput) {
            int limit = lease.maximumBytes();
            pickSelection(() -> {
                Path path = userInput.call();
                if (path == null) return null;
                byte[] data = read(path, limit);
                if (data.length == 0) throw new IOException("Empty attachment");
                return new UiImageTransfer.Selection(data, MediaView.Format.FILE, null,
                        FileAttachmentLabel.safeName(path.getFileName().toString()));
            });
        }

        private void pickSelection(Callable<UiImageTransfer.Selection> selection) {
            if (expired() || choosing != null || uploading != null || receipt != null) return;
            clear();
            try {
                choosing = WORKERS.submit(selection);
            } catch (RejectedExecutionException full) { failed = true; }
        }

        void recordOrStop() {
            if (recording != null) {
                recording.finish();
                return;
            }
            if (expired() || choosing != null || uploading != null || receipt != null) return;
            clear();
            var capture = new VoiceNoteCapture(lease.maximumBytes(), VoiceInput.Settings.read());
            try {
                choosing = WORKERS.submit(capture::record);
                recording = capture;
            } catch (RejectedExecutionException full) { failed = true; }
        }

        void previewVoice() {
            if (listening != null && !listening.isDone()) {
                listening.cancel(true);
                listening = null;
                return;
            }
            if (selection == null || selection.format() != MediaView.Format.WAV || uploading != null) return;
            var note = voicePreview;
            if (note == null) return;
            String device = Minecraft.getInstance().options.soundDevice().get();
            playbackFailed = false;
            playhead = 0;
            try {
                listening = WORKERS.submit(() -> {
                    try (var player = new MultimediaPlayback(device)) {
                        player.playVoiceNote(note.samples(), note.rate(), position -> playhead = position);
                    }
                    return null;
                });
            } catch (RejectedExecutionException full) {
                playbackFailed = true;
            }
        }

        void beginUpload() {
            if (expired() || selection == null || uploading != null || receipt != null) return;
            stopPreview();
            AttachmentInput input = lease;
            UiImageTransfer.Selection image = selection;
            progress.set(0);
            failed = false;
            try { uploading = WORKERS.submit(() -> UiImageTransfer.upload(input, image, progress)); }
            catch (RejectedExecutionException full) { failed = true; }
        }

        void tick(Predicate<String> notify) {
            if (expired()) { clear(); return; }
            if (listening != null && listening.isDone()) {
                try { listening.get(); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (java.util.concurrent.ExecutionException error) { playbackFailed = true; }
                catch (java.util.concurrent.CancellationException stopped) { }
                finally { listening = null; }
            }
            if (choosing != null && choosing.isDone()) {
                try {
                    selection = choosing.get();
                    if (selection != null && selection.preview() != null) installPreview(selection.preview());
                    if (selection != null && selection.format() == MediaView.Format.WAV)
                        voicePreview = RemoteMediaView.VoiceNote.decode(selection.bytes());
                } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (java.util.concurrent.ExecutionException failure) {
                    failed = true;
                    if (recording != null) com.mojang.logging.LogUtils.getLogger().warn(
                            "ExpertBridge voice-note capture failed: {}", failure.getCause().getClass().getSimpleName());
                }
                catch (java.util.concurrent.CancellationException cancelled) { }
                catch (Exception invalidRecording) { failed = true; selection = null; }
                finally { choosing = null; recording = null; }
            }
            if (uploading != null && uploading.isDone()) {
                try { receipt = uploading.get(); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failure) { failed = true; }
                finally { uploading = null; }
            }
            if (receipt != null && notify.test(receipt)) clear();
        }

        private void installPreview(BufferedImage source) {
            previewWidth = source.getWidth();
            previewHeight = source.getHeight();
            var image = new NativeImage(previewWidth, previewHeight, false);
            for (int y = 0; y < previewHeight; y++)
                for (int x = 0; x < previewWidth; x++) image.setPixel(x, y, source.getRGB(x, y));
            var texture = new DynamicTexture(() -> "ExpertBridge attachment preview", image);
            Minecraft.getInstance().getTextureManager().register(textureId, texture);
            textureInstalled = true;
        }

        private void stopPreview() {
            if (listening != null) listening.cancel(true);
            listening = null;
            playbackFailed = false;
        }

        void clear() {
            stopPreview();
            if (recording != null) recording.finish();
            recording = null;
            if (choosing != null) choosing.cancel(true);
            if (uploading != null) uploading.cancel(true);
            if (choosing != null || uploading != null) WORKERS.purge();
            if (textureInstalled) Minecraft.getInstance().getTextureManager().release(textureId);
            choosing = null;
            uploading = null;
            selection = null;
            voicePreview = null;
            playhead = 0;
            receipt = null;
            textureInstalled = failed = false;
        }
    }

    private final State state;
    private final Font font;
    private UiPresentation presentation = UiPresentation.DEFAULTS;

    void style(UiPresentation style) { presentation = style; }
    private final Predicate<String> receipt;

    RemoteAttachmentInput(Font font, int x, int y, int width, int height, String title,
                          AttachmentInput lease, State state, Predicate<String> receipt) {
        super(x, y, width, height, Component.literal(title));
        this.font = font;
        this.state = state;
        this.receipt = receipt;
        state.configure(lease);
    }

    void update(AttachmentInput lease) { state.configure(lease); }
    void tick() { state.tick(receipt); }

    void drop(Path chosen) {
        if (voice()) return;
        if (file()) { state.pickFile(() -> chosen); return; }
        int limit = state.lease.maximumBytes();
        state.pick(() -> read(chosen, limit));
    }

    private void previewImage() {
        var selected = state.selection;
        if (state.textureInstalled && selected != null) {
            ClientImageViewer.show(state.textureId, state.previewWidth, state.previewHeight, getMessage(),
                    () -> state.textureInstalled && state.selection == selected, () -> {}, null);
        }
    }

    private boolean voice() { return state.lease.formats().contains(MediaView.Format.WAV); }
    private boolean file() { return state.lease.formats().contains(MediaView.Format.FILE); }

    private void choose() {
        if (voice()) {
            state.recordOrStop();
            return;
        }
        Callable<Path> chooser = () -> {
            String path = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog(
                    ClientBridge.text(file() ? "ui_file_choose" : "ui_attachment_choose").getString(), "", null, "", false);
            return path == null ? null : Path.of(path);
        };
        if (file()) state.pickFile(chooser);
        else {
            int limit = state.lease.maximumBytes();
            state.pick(() -> {
                Path path = chooser.call();
                return path == null ? null : read(path, limit);
            });
        }
    }

    private static byte[] read(Path path, int limit) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > limit)
            throw new IOException("Attachment file is unavailable or too large");
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = input.readNBytes(limit + 1);
            if (data.length > limit) throw new IOException("Attachment size limit");
            return data;
        }
    }

    private void paste() {
        if (!state.lease.formats().contains(MediaView.Format.PNG)) return;
        state.pick(() -> {
            var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null;
            var source = (java.awt.Image) clipboard.getData(DataFlavor.imageFlavor);
            int width = source.getWidth(null), height = source.getHeight(null);
            if (width < 1 || height < 1 || (long) width * height > MediaView.MAX_PIXELS)
                throw new IOException("Clipboard image dimensions exceed limits");
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            var graphics = image.createGraphics();
            try { graphics.drawImage(source, 0, 0, null); }
            finally { graphics.dispose(); }
            var out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        });
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (!active || event.button() != 0 || !isMouseOver(event.x(), event.y())) return false;
        if (state.recording != null) {
            if (event.y() >= getY() + height - 19) {
                double part = (event.x() - getX()) / width;
                if (part < 1 / 3d) state.recording.togglePause();
                else if (part < 2 / 3d) state.recording.finish();
                else state.clear();
            }
        } else if (state.selection == null) choose();
        else if (event.y() >= getY() + height - 19) {
            if (event.x() >= getX() + width / 2) state.clear();
            else state.beginUpload();
        } else if (voice()) state.previewVoice();
        else previewImage();
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (!active || !isFocused()) return false;
        if (event.key() == GLFW_KEY_V && event.modifiers() == GLFW_MOD_CONTROL) { paste(); return true; }
        if (event.key() == GLFW_KEY_SPACE && state.recording != null) { state.recording.togglePause(); return true; }
        if (event.key() == GLFW_KEY_SPACE && state.selection != null) {
            if (voice()) state.previewVoice();
            else previewImage();
            return true;
        }
        if (event.key() == GLFW_KEY_ENTER) {
            if (state.selection == null) choose();
            else state.beginUpload();
            return true;
        }
        if (event.key() == GLFW_KEY_ESCAPE && (state.selection != null || state.choosing != null)) {
            state.clear();
            return true;
        }
        return false;
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        int x = getX(), y = getY();
        var theme = presentation.theme();
        int radius = presentation.appearance() == null ? 0 : presentation.appearance().controlRadius();
        RemoteUiAppearance.rounded(graphics, x, y, width, height, radius, theme.background());
        if (state.recording != null) {
            renderRecording(graphics, x, y, theme, radius);
            return;
        }
        if (state.selection == null) {
            String key = state.expired() ? "ui_media_expired" : state.failed ? (voice() ? "ui_voice_capture_failed" : "ui_attachment_failed")
                    : state.recording != null ? "ui_voice_stop"
                    : state.choosing != null ? (voice() ? "ui_voice_loading" : "ui_media_loading")
                    : voice() ? "ui_voice_record" : file() ? "ui_file_choose" : "ui_attachment_choose";
            var label = ClientBridge.text(key).getString();
            if (voice() && width >= 46 && height >= 28) {
                int center = x + width / 2;
                graphics.fill(center - 11, y + 4, center + 11, y + 25, 0xff2e506a);
                ComposerIcon.MICROPHONE.draw(graphics, center - 7, y + 7, 0xffddf6ff);
                if (height >= 39) graphics.drawCenteredString(font, font.plainSubstrByWidth(label, width - 8), center, y + 27, 0xffeeeeff);
            } else graphics.drawCenteredString(font, font.plainSubstrByWidth(label, width - 8), x + width / 2, y + 10, 0xffeeeeff);
            return;
        }
        if (state.textureInstalled) {
            double scale = Math.min((double) (width - 10) / state.previewWidth, (double) (height - 24) / state.previewHeight);
            int w = Math.max(1, (int) (state.previewWidth * scale)), h = Math.max(1, (int) (state.previewHeight * scale));
            graphics.blit(RenderPipelines.GUI_TEXTURED, state.textureId, x + (width - w) / 2, y + 2, 0, 0, w, h,
                    state.previewWidth, state.previewHeight, state.previewWidth, state.previewHeight);
        }
        if (file()) {
            ComposerIcon.FILE.draw(graphics, x + 7, y + 5, theme.interactive());
            String name = font.plainSubstrByWidth(state.selection.fileName(), Math.max(1, width - 34));
            graphics.drawString(font, name, x + 27, y + 4, theme.text(), false);
            graphics.drawString(font, FileAttachmentLabel.size(state.selection.bytes().length), x + 27, y + 15, theme.muted(), false);
        }
        if (voice() && state.voicePreview != null) {
            var note = state.voicePreview;
            double seconds = note.samples().length / (double) note.rate();
            String action = state.listening != null ? "ui_voice_preview_stop"
                    : state.playbackFailed ? "ui_voice_playback_failed" : "ui_voice_preview_play";
            String time = String.format(java.util.Locale.ROOT, "%.1f s", seconds);
            RemoteUiAppearance.rounded(graphics, x + 5, y + 3, width - 10, height - 26, radius, theme.elevated());
            graphics.drawString(font, time, x + width - 37, y + 8, theme.muted(), false);
            graphics.drawString(font, font.plainSubstrByWidth(ClientBridge.text(action).getString(), width - 52),
                    x + 12, y + 8, theme.text(), false);
            if (height >= 54) {
                int middle = y + (height - 10) / 2;
                float progress = state.listening == null ? 0 : (float) state.playhead / note.samples().length;
                for (int i = 0; i < note.waveform().length; i++) {
                    int barX = x + 12 + i * (width - 24) / note.waveform().length;
                    int bar = 1 + Math.round(note.waveform()[i] * Math.min(7, (height - 44) / 2f));
                    graphics.fill(barX, middle - bar, barX + 2, middle + bar,
                            (float) i / note.waveform().length < progress ? theme.interactive() : theme.muted());
                }
            }
        }
        String upload = state.uploading != null ? state.progress.get() + "%"
                : state.failed ? ClientBridge.text("ui_attachment_retry").getString()
                : ClientBridge.text(voice() ? "ui_voice_send" : "ui_attachment_upload").getString();
        drawControl(graphics, upload, x, y + height - 19, width / 2, radius, theme);
        drawControl(graphics, ClientBridge.text("ui_attachment_cancel").getString(), x + width / 2, y + height - 19,
                width - width / 2, radius, theme);
    }

    private void renderRecording(GuiGraphics graphics, int x, int y, UiPresentation.Theme theme, int radius) {
        var capture = state.recording;
        String elapsed = String.format(java.util.Locale.ROOT, "%.1f s", capture.millis() / 1000d);
        boolean paused = capture.paused();
        graphics.fill(x + 7, y + 7, x + 12, y + 12, paused ? theme.muted() : theme.error());
        graphics.drawString(font, elapsed, x + 17, y + 6, theme.text(), false);
        if (height >= 39) {
            int start = x + 58, span = width - 66;
            int center = y + (height - 20) / 2;
            for (int i = 0; i < capture.bars() && span > capture.bars() * 2; i++) {
                int px = start + i * span / capture.bars();
                int amplitude = 1 + capture.bar(i) * Math.max(2, (height - 27) / 2) / 100;
                graphics.fill(px, center - amplitude, px + 2, center + amplitude, paused ? theme.muted() : theme.error());
            }
        }
        int step = width / 3, footer = y + height - 19;
        drawControl(graphics, ClientBridge.text(paused ? "ui_voice_resume" : "ui_voice_pause").getString(), x, footer, step, radius, theme);
        drawControl(graphics, ClientBridge.text("ui_voice_finish").getString(), x + step, footer, step, radius, theme);
        drawControl(graphics, ClientBridge.text("ui_attachment_cancel").getString(), x + step * 2, footer, width - step * 2, radius, theme);
    }

    private void drawControl(GuiGraphics graphics, String label, int x, int y, int width, int radius, UiPresentation.Theme theme) {
        RemoteUiAppearance.rounded(graphics, x + 1, y + 1, width - 2, 17, radius, theme.elevated());
        RemoteUiAppearance.centered(graphics, font, label, x, y + 5, width, theme.text());
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}

package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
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

import java.util.UUID;
import java.util.Locale;
import java.nio.file.Path;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class RemoteMediaView extends AbstractWidget {
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> Thread.ofPlatform().name("ExpertBridge media worker").daemon().unstarted(task));
    static { WORKERS.allowCoreThreadTimeOut(true); }

    record VoiceNote(short[] samples, int rate, float[] waveform) {
        static VoiceNote decode(byte[] wave) throws Exception {
            try (var stream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wave))) {
                var format = stream.getFormat();
                long frames = stream.getFrameLength();
                int rate = (int) format.getSampleRate();
                if (!AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
                        || rate != 16_000 && rate != 44_100 && rate != 48_000
                        || format.getSampleSizeInBits() != 16 || format.getChannels() != 1 || format.isBigEndian()
                        || frames <= 0 || frames > rate * 10L) throw new IOException("Invalid voice note format");
                int bytes = Math.toIntExact(frames * 2);
                byte[] pcm = stream.readNBytes(bytes);
                if (pcm.length != bytes) throw new IOException("Truncated voice note");
                var samples = new short[(int) frames];
                ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
                float[] waveform = new float[32];
                float peak = 0;
                for (int i = 0; i < waveform.length; i++) {
                    int start = i * samples.length / waveform.length;
                    int end = (i + 1) * samples.length / waveform.length;
                    double sum = 0;
                    for (int sample = start; sample < end; sample++) sum += (double) samples[sample] * samples[sample];
                    waveform[i] = (float) Math.sqrt(sum / Math.max(1, end - start));
                    peak = Math.max(peak, waveform[i]);
                }
                if (peak > 0) for (int i = 0; i < waveform.length; i++) waveform[i] /= peak;
                return new VoiceNote(samples, rate, waveform);
            }
        }
    }

    private static final class VoiceState {
        volatile VoiceNote note;
        volatile int position;
        VoiceState(VoiceNote note) { this.note = note; }
    }

    static final class Resource {
        private static final float[] SPEEDS = {.75f, 1, 1.25f, 1.5f, 2};
        private final Identifier textureId = Identifier.fromNamespaceAndPath("expertbridge", "ui_media/" + UUID.randomUUID());
        private MediaView view;
        private Future<UiImageTransfer.Image> pending;
        private Future<Boolean> saving;
        private Future<?> audio;
        private VoiceState voice = new VoiceState(null);
        private int speedIndex = 1;
        private long openedAt;
        private UiImageTransfer.Image image;
        private DynamicTexture texture;
        private int frame;
        private long elapsed, lastFrameTime;
        private boolean playing, failed;
        private boolean saved, saveFailed;
        private final java.util.concurrent.atomic.AtomicInteger saveProgress = new java.util.concurrent.atomic.AtomicInteger();
        private net.minecraft.client.gui.screens.Screen viewerRequestedBy;
        private Component viewerTitle;
        private MediaView.Ref attemptedAutoLoad;
        private long nextAutoLoad;
        private int autoAttempts;

        void update(MediaView value) {
            if (!value.equals(view) && (view == null || !value.origin().equals(view.origin())
                    || !value.content().id().equals(view.content().id())
                    || !value.content().sha256().equals(view.content().sha256()) || value.animate() != view.animate())) clear();
            view = value;
        }

        boolean expired() { return view.content().expiresAtMillis() <= System.currentTimeMillis(); }

        void click() {
            if (expired() || pending != null) return;
            if (voice()) {
                toggleVoice();
                return;
            }
            if (image != null) {
                playing = !playing;
                lastFrameTime = 0;
                return;
            }
            MediaView requested = view;
            try {
                pending = WORKERS.submit(() -> UiImageTransfer.load(requested));
                failed = false;
            } catch (RejectedExecutionException full) { failed = true; }
        }

        boolean voice() { return view.content().format() == MediaView.Format.WAV; }
        boolean file() { return view.content().format() == MediaView.Format.FILE; }

        boolean needsChatGrant() { return expired() || failed; }

        void loadChatPreview() { loadSameServerPreview(); }

        void loadSameServerPreview() {
            if (image != null || pending != null || expired() || voice() || file() || !ClientBridge.active()
                    || MediaView.httpsPin(view.origin()).isEmpty()) return;
            long now = System.nanoTime();
            if (view.content().equals(attemptedAutoLoad) && (autoAttempts >= 3 || now < nextAutoLoad)) return;
            var listener = Minecraft.getInstance().getConnection();
            if (listener == null || !(listener.getConnection().getRemoteAddress() instanceof java.net.InetSocketAddress address)
                    || address.getAddress() == null) return;
            String host = view.origin().getHost();
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            if (!host.equalsIgnoreCase(address.getAddress().getHostAddress())) return;
            if (!view.content().equals(attemptedAutoLoad)) autoAttempts = 0;
            attemptedAutoLoad = view.content();
            nextAutoLoad = now + TimeUnit.SECONDS.toNanos(1L << autoAttempts++);
            click();
        }

        private void toggleVoice() {
            if (audio != null) {
                pauseVoice();
                return;
            }
            startVoice(voice.note != null && voice.position >= voice.note.samples().length ? 0 : voice.position);
        }

        private void pauseVoice() {
            if (audio != null) audio.cancel(true);
            audio = null;
            var paused = new VoiceState(voice.note);
            paused.position = voice.position;
            voice = paused;
        }

        private void seek(double fraction) {
            if (voice.note == null || expired()) return;
            boolean resume = audio != null;
            pauseVoice();
            voice.position = (int) Math.round(fraction * (voice.note.samples().length - 1));
            if (resume) startVoice(voice.position);
        }

        private void nextSpeed() {
            if (expired()) return;
            boolean resume = audio != null;
            pauseVoice();
            speedIndex = (speedIndex + 1) % SPEEDS.length;
            if (resume) startVoice(voice.position);
        }

        private void startVoice(int start) {
            MediaView requested = view;
            String device = Minecraft.getInstance().options.soundDevice().get();
            var state = new VoiceState(voice.note);
            state.position = start;
            voice = state;
            float speed = SPEEDS[speedIndex];
            try {
                audio = WORKERS.submit(() -> {
                    if (state.note == null) state.note = VoiceNote.decode(UiImageTransfer.fetch(requested,
                            System.nanoTime() + TimeUnit.SECONDS.toNanos(12)));
                    if (Thread.currentThread().isInterrupted()) return null;
                    try (var playback = new MultimediaPlayback(device)) {
                        playback.playVoiceNote(state.note.samples(), state.note.rate(), start, speed, frame -> state.position = frame);
                    }
                    return null;
                });
                failed = false;
            } catch (RejectedExecutionException full) { failed = true; }
        }

        void tick() {
            if (expired()) { clear(); return; }
            if (audio != null && audio.isDone()) {
                try { audio.get(); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (java.util.concurrent.ExecutionException failure) { failed = true; }
                catch (java.util.concurrent.CancellationException cancelled) { }
                finally { audio = null; }
            }
            if (saving != null && saving.isDone()) {
                try { saved = saving.get(); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failure) { saveFailed = true; }
                finally { saving = null; }
            }
            if (pending == null || !pending.isDone()) return;
            UiImageTransfer.Image decoded;
            try { decoded = pending.get(); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                pending = null;
                return;
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failure) {
                pending = null;
                viewerRequestedBy = null;
                viewerTitle = null;
                failed = true;
                return;
            }
            pending = null;
            image = decoded;
            openedAt = System.nanoTime();
            texture = new DynamicTexture(() -> "ExpertBridge UI media", new NativeImage(image.width(), image.height(), false));
            fill(0);
            Minecraft.getInstance().getTextureManager().register(textureId, texture);
            playing = view.animate() && image.frames().size() > 1
                    && ClientUiPreferences.enabled(ClientUiPreferences.Option.ANIMATED_IMAGES)
                    && !ClientUiPreferences.enabled(ClientUiPreferences.Option.REDUCE_MOTION);
            if (viewerRequestedBy != null && viewerRequestedBy == Minecraft.getInstance().screen) openImage(viewerTitle);
            viewerRequestedBy = null;
            viewerTitle = null;
        }

        void activate(Component title) {
            if (file()) save();
            else if (voice()) click();
            else if (!openImage(title) && !expired()) {
                viewerRequestedBy = Minecraft.getInstance().screen;
                viewerTitle = title;
                click();
            }
        }

        private boolean openImage(Component title) {
            return openImage(title, null);
        }

        private boolean openImage(Component title, ClientImageViewer.Navigation navigation) {
            var selected = image;
            return selected != null && !expired()
                    && ClientImageViewer.show(textureId, selected.width(), selected.height(), title,
                            () -> image == selected && !expired(), this::paintFrame, this::save, navigation);
        }

        void save() {
            if (image == null && !file() || expired() || saving != null) return;
            var requested = view;
            boolean document = file();
            String title = ClientBridge.text(document ? "ui_file_save" : "ui_media_save").getString();
            String name = document ? FileAttachmentLabel.safeName(requested.fallback())
                    : "image." + requested.content().format().name().toLowerCase(Locale.ROOT);
            saved = saveFailed = false;
            saveProgress.set(0);
            try {
                saving = WORKERS.submit(() -> {
                    String target = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_saveFileDialog(title, name, null, "");
                    if (target == null || Thread.currentThread().isInterrupted()) return false;
                    UiImageTransfer.save(requested, Path.of(target), saveProgress::set);
                    return true;
                });
            } catch (RejectedExecutionException full) { saveFailed = true; }
        }

        void paintFrame() {
            if (!playing || image == null || image.durationMillis() <= 0) return;
            long now = System.nanoTime() / 1_000_000;
            if (lastFrameTime > 0) elapsed = (elapsed + Math.min(150, now - lastFrameTime)) % image.durationMillis();
            lastFrameTime = now;
            long boundary = 0;
            for (int i = 0; i < image.frames().size(); i++) {
                boundary += image.frames().get(i).millis();
                if (elapsed < boundary) {
                    if (frame != i) fill(i);
                    break;
                }
            }
        }

        private void fill(int index) {
            var pixels = texture.getPixels();
            int[] data = image.frames().get(index).pixels();
            for (int i = 0; i < data.length; i++) pixels.setPixel(i % image.width(), i / image.width(), data[i]);
            texture.upload();
            frame = index;
        }

        void clear() {
            if (audio != null) {
                audio.cancel(true);
                WORKERS.purge();
                audio = null;
            }
            if (pending != null) {
                pending.cancel(true);
                WORKERS.purge();
                pending = null;
            }
            if (saving != null) {
                saving.cancel(true);
                WORKERS.purge();
                saving = null;
            }
            if (texture != null) Minecraft.getInstance().getTextureManager().release(textureId);
            texture = null;
            image = null;
            voice = new VoiceState(null);
            openedAt = 0;
            elapsed = lastFrameTime = 0;
            frame = 0;
            failed = playing = saved = saveFailed = false;
            attemptedAutoLoad = null;
            viewerRequestedBy = null;
            viewerTitle = null;
        }
    }

    private final Font font;
    private final Resource resource;
    private UiPresentation.Theme theme = UiPresentation.DEFAULT;
    private boolean limitedMotion;
    private java.util.function.BooleanSupplier previewAction;
    private float hover;
    private long drawAt;

    RemoteMediaView(Font font, int x, int y, int width, int height, MediaView view, Resource resource) {
        super(x, y, width, height, Component.literal(view.fallback()));
        this.font = font;
        this.resource = resource;
        resource.update(view);
    }

    void style(UiPresentation.Theme theme, boolean reducedMotion) {
        this.theme = theme;
        this.limitedMotion = reducedMotion;
    }

    void previewAction(java.util.function.BooleanSupplier action) { previewAction = action; }

    boolean imageReady() { return active && resource.image != null && !resource.expired(); }

    boolean openGallery(ClientImageViewer.Navigation navigation) { return resource.openImage(getMessage(), navigation); }

    boolean galleryClick(MouseButtonEvent event) {
        return event.button() == 0 && imageReady() && isMouseOver(event.x(), event.y())
                && (height < 32 || event.y() < getY() + height - 14);
    }

    void update(MediaView view) {
        resource.update(view);
        setMessage(Component.literal(view.fallback()));
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (!active || !isMouseOver(event.x(), event.y())) return false;
        if (previewAction != null && event.button() == 0) return previewAction.getAsBoolean();
        if (event.button() == 0 && resource.voice() && width >= 100 && event.x() >= getX() + 29) {
            if (event.x() >= getX() + width - 34) resource.nextSpeed();
            else if (resource.voice.note == null) resource.click();
            else resource.seek(Math.clamp((event.x() - getX() - 29) / (width - 66), 0, 1));
            return true;
        }
        if (event.button() == 0 && resource.image != null && height >= 32 && event.y() >= getY() + height - 14) {
            if (resource.image.frames().size() > 1 && event.x() < getX() + width / 2) resource.click();
            else resource.save();
        }
        else if (event.button() == 0) resource.activate(getMessage());
        else return false;
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (!active || !isFocused()) return false;
        if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_S && event.modifiers() == org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL) {
            resource.save();
            return true;
        }
        if (event.key() != org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && event.key() != org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE) return false;
        if (previewAction != null) return previewAction.getAsBoolean();
        resource.activate(getMessage());
        return true;
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        int x = getX(), y = getY();
        boolean motion = !limitedMotion && !ClientUiPreferences.enabled(ClientUiPreferences.Option.REDUCE_MOTION);
        long now = System.nanoTime();
        float elapsed = drawAt == 0 ? 1f : Math.min(1f, (now - drawAt) / 140_000_000f);
        drawAt = now;
        float target = active && (isFocused() || isMouseOver(mx, my)) ? 1 : 0;
        hover = motion ? hover + (target - hover) * elapsed : target;
        if (previewAction == null || hover > .05f)
            fillCard(graphics, x, y, width, height, blend(theme.panel(), theme.elevated(), hover));
        if (resource.file()) {
            renderFile(graphics, x, y);
            return;
        }
        if (resource.voice()) {
            renderVoice(graphics, x, y);
            return;
        }
        if (active) resource.loadSameServerPreview();
        if (resource.image == null || resource.expired() || !active) {
            String text = resource.expired() ? ClientBridge.text("ui_media_expired").getString()
                    : resource.pending != null ? ClientBridge.text("ui_media_loading").getString()
                    : resource.failed ? ClientBridge.text("ui_media_failed").getString()
                    : ClientBridge.text("ui_media_load", Component.literal(resource.view.origin().getAuthority())).getString();
            int textWidth = Math.max(0, width - 12);
            graphics.drawString(font, font.plainSubstrByWidth(getMessage().getString(), textWidth), x + 6, y + 5, theme.text(), false);
            if (height >= 28) graphics.drawString(font, font.plainSubstrByWidth(text, textWidth), x + 6, y + 17,
                    resource.failed ? theme.error() : theme.muted(), false);
            return;
        }
        resource.paintFrame();
        var image = resource.image;
        int imageHeight = previewAction == null && height >= 32 ? height - 14 : height;
        double scale = Math.min((double) width / image.width(), (double) imageHeight / image.height());
        int iw = Math.max(1, (int) (image.width() * scale));
        int ih = Math.max(1, (int) (image.height() * scale));
        graphics.enableScissor(x, y, x + width, y + imageHeight);
        float entering = motion ? Math.clamp((now - resource.openedAt) / 180_000_000f, 0, 1) : 1;
        int revealOffset = Math.round(3 * (1 - entering) * (1 - entering));
        graphics.blit(RenderPipelines.GUI_TEXTURED, resource.textureId, x + (width - iw) / 2, y + (imageHeight - ih) / 2 + revealOffset,
                0, 0, iw, ih, image.width(), image.height(), image.width(), image.height());
        graphics.disableScissor();
        if (imageHeight < height) {
            String key = resource.saving != null ? "ui_media_saving" : resource.saved ? "ui_media_saved"
                    : resource.saveFailed ? "ui_media_save_failed" : "ui_media_save";
            boolean animated = image.frames().size() > 1;
            int saveWidth = animated ? width / 2 : width;
            if (animated) RemoteUiAppearance.centered(graphics, font, resource.playing ? "GIF Ⅱ" : "GIF ▷",
                    x, y + imageHeight + 3, width - saveWidth, theme.interactive());
            RemoteUiAppearance.centered(graphics, font, ClientBridge.text(key).getString(), x + width - saveWidth,
                    y + imageHeight + 3, saveWidth, theme.muted());
        }
    }

    private void renderFile(GuiGraphics graphics, int x, int y) {
        ComposerIcon.FILE.draw(graphics, x + 7, y + 6, theme.interactive());
        int textLeft = x + 27, available = Math.max(1, width - 34);
        graphics.drawString(font, font.plainSubstrByWidth(getMessage().getString(), available), textLeft, y + 5, theme.text(), false);
        String label = resource.expired() ? ClientBridge.text("ui_media_expired").getString()
                : resource.saving != null ? ClientBridge.text("ui_media_saving").getString() + " " + resource.saveProgress.get() + "%"
                : resource.saveFailed ? ClientBridge.text("ui_media_save_failed").getString()
                : resource.saved ? ClientBridge.text("ui_media_saved").getString()
                : FileAttachmentLabel.size(resource.view.content().bytes()) + " · " + ClientBridge.text("ui_file_save").getString();
        graphics.drawString(font, font.plainSubstrByWidth(label, available), textLeft, y + 17,
                resource.saveFailed ? theme.error() : theme.muted(), false);
        if (resource.saving != null) {
            int right = textLeft + available;
            graphics.fill(textLeft, y + height - 4, right, y + height - 3, theme.border());
            graphics.fill(textLeft, y + height - 4, textLeft + available * resource.saveProgress.get() / 100,
                    y + height - 3, theme.interactive());
        }
    }

    private void renderVoice(GuiGraphics graphics, int x, int y) {
        var state = resource.voice;
        VoiceNote data = state.note;
        boolean playing = resource.audio != null;
        int centerY = y + height / 2;
        int iconX = x + 5;
        int accent = resource.expired() || !active ? theme.border() : theme.interactive();
        fillCard(graphics, iconX, centerY - 9, 18, 18, accent);
        int ink = (accent >>> 8 & 255) >= 128 ? 0xff151923 : 0xfff5f7ff;
        if (playing) {
            graphics.fill(iconX + 6, centerY - 4, iconX + 8, centerY + 4, ink);
            graphics.fill(iconX + 10, centerY - 4, iconX + 12, centerY + 4, ink);
        }
        else for (int i = 0; i < 6; i++)
            graphics.fill(iconX + 7 + i, centerY - (6 - i) / 2, iconX + 8 + i, centerY + (7 - i) / 2, ink);

        int start = x + 29;
        boolean speed = width >= 100;
        int space = width - (speed ? 66 : 35);
        if (space < 10) return;
        boolean error = resource.failed || resource.expired();
        String label = error ? ClientBridge.text(resource.expired() ? "ui_media_expired" : "ui_voice_playback_failed").getString()
                : data == null ? (playing ? ClientBridge.text("ui_voice_loading").getString() : getMessage().getString())
                : timeLabel(state.position, data.rate()) + " / " + timeLabel(data.samples().length, data.rate());
        if (data != null && !error) {
            int bars = Math.min(32, space / 3);
            int progress = Math.clamp(state.position * bars / data.samples().length, 0, bars);
            int center = y + Math.max(8, (height - 12) / 2);
            for (int index = 0; index < bars; index++) {
                int px = start + index * space / bars;
                int amplitude = 1 + Math.round(5 * data.waveform()[index * data.waveform().length / bars]);
                graphics.fill(px, center - amplitude, px + 2, center + amplitude, index < progress ? accent : theme.border());
            }
        } else {
            int center = y + Math.max(8, (height - 12) / 2);
            graphics.fill(start, center, x + width - 6, center + 1, theme.border());
        }
        graphics.drawString(font, font.plainSubstrByWidth(label, space), start, y + Math.max(13, height - 12),
                error ? theme.error() : theme.muted(), false);
        if (speed) {
            fillCard(graphics, x + width - 34, centerY - 7, 29, 14, theme.elevated());
            float rate = Resource.SPEEDS[resource.speedIndex];
            String text = (rate == Math.round(rate) ? Integer.toString(Math.round(rate)) : Float.toString(rate)) + "×";
            RemoteUiAppearance.centered(graphics, font, text, x + width - 34, centerY - 4, 29, theme.text());
        }
    }

    private static String timeLabel(int frames, int rate) {
        int tenths = frames * 10 / rate;
        return tenths / 10 + "." + tenths % 10 + " s";
    }

    private static void fillCard(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x + 2, y, x + width - 2, y + height, color);
        graphics.fill(x, y + 2, x + 2, y + height - 2, color);
        graphics.fill(x + width - 2, y + 2, x + width, y + height - 2, color);
    }

    static int blend(int base, int target, float ratio) {
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8)
            result |= Math.round((base >>> shift & 255) * (1 - ratio) + (target >>> shift & 255) * ratio) << shift;
        return result;
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}

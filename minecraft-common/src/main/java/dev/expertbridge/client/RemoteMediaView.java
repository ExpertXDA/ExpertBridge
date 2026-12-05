package dev.expertbridge.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.expertbridge.api.MediaView;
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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class RemoteMediaView extends AbstractWidget {
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> Thread.ofPlatform().name("ExpertBridge media worker").daemon().unstarted(task));
    static { WORKERS.allowCoreThreadTimeOut(true); }

    static final class Resource {
        private final Identifier textureId = Identifier.fromNamespaceAndPath("expertbridge", "ui_media/" + UUID.randomUUID());
        private MediaView view;
        private Future<UiImageTransfer.Image> pending;
        private Future<Boolean> saving;
        private Future<?> audio;
        private UiImageTransfer.Image image;
        private DynamicTexture texture;
        private int frame;
        private long elapsed, lastFrameTime;
        private boolean playing, failed;
        private boolean saved, saveFailed;

        void update(MediaView value) {
            if (!value.equals(view)) clear();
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

        private void toggleVoice() {
            if (audio != null) {
                audio.cancel(true);
                audio = null;
                return;
            }
            MediaView requested = view;
            try {
                audio = WORKERS.submit(() -> {
                    byte[] data = UiImageTransfer.fetch(requested, System.nanoTime() + TimeUnit.SECONDS.toNanos(12));
                    try (var bytes = new java.io.ByteArrayInputStream(data);
                         var stream = javax.sound.sampled.AudioSystem.getAudioInputStream(bytes);
                         var line = javax.sound.sampled.AudioSystem.getClip()) {
                        var format = stream.getFormat();
                        if (!javax.sound.sampled.AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
                                || format.getSampleRate() != 16000 || format.getSampleSizeInBits() != 16
                                || format.getChannels() != 1 || format.isBigEndian()
                                || stream.getFrameLength() <= 0 || stream.getFrameLength() > 160000)
                            throw new java.io.IOException("Invalid voice note format");
                        if (Thread.currentThread().isInterrupted()) return null;
                        line.open(stream);
                        line.start();
                        while (line.getFramePosition() < line.getFrameLength() && !Thread.currentThread().isInterrupted())
                            Thread.sleep(25L);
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
                failed = true;
                return;
            }
            pending = null;
            image = decoded;
            texture = new DynamicTexture(() -> "ExpertBridge UI media", new NativeImage(image.width(), image.height(), false));
            fill(0);
            Minecraft.getInstance().getTextureManager().register(textureId, texture);
            playing = view.animate() && image.frames().size() > 1
                    && ClientUiPreferences.enabled(ClientUiPreferences.Option.ANIMATED_IMAGES)
                    && !ClientUiPreferences.enabled(ClientUiPreferences.Option.REDUCE_MOTION);
        }

        void save() {
            if (image == null || expired() || saving != null) return;
            var requested = view;
            String title = ClientBridge.text("ui_media_save").getString();
            String name = "image." + requested.content().format().name().toLowerCase(Locale.ROOT);
            saved = saveFailed = false;
            try {
                saving = WORKERS.submit(() -> {
                    String target = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_saveFileDialog(title, name, null, "");
                    if (target == null || Thread.currentThread().isInterrupted()) return false;
                    UiImageTransfer.save(requested, Path.of(target));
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
            elapsed = lastFrameTime = 0;
            frame = 0;
            failed = playing = saved = saveFailed = false;
        }
    }

    private final Font font;
    private final Resource resource;
    private boolean zoom;

    RemoteMediaView(Font font, int x, int y, int width, int height, MediaView view, Resource resource) {
        super(x, y, width, height, Component.literal(view.fallback()));
        this.font = font;
        this.resource = resource;
        resource.update(view);
    }

    void update(MediaView view) {
        resource.update(view);
        setMessage(Component.literal(view.fallback()));
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (!active || !isMouseOver(event.x(), event.y())) return false;
        if (event.button() == 0 && resource.image != null && height >= 32 && event.y() >= getY() + height - 14) resource.save();
        else if (event.button() == 0) resource.click();
        else if (event.button() == 1 && resource.image != null) zoom = !zoom;
        else return false;
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (!active || !isFocused()) return false;
        if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && zoom) { zoom = false; return true; }
        if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_S && event.modifiers() == org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL) {
            resource.save();
            return true;
        }
        if (event.key() != org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && event.key() != org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE) return false;
        resource.click();
        return true;
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        int x = getX(), y = getY();
        graphics.fill(x, y, x + width, y + height, 0xee151821);
        if (resource.image == null || resource.expired() || !active) {
            String text = resource.expired() ? ClientBridge.text("ui_media_expired").getString()
                    : resource.pending != null ? ClientBridge.text("ui_media_loading").getString()
                    : resource.failed ? ClientBridge.text("ui_media_failed").getString()
                    : resource.voice() ? ClientBridge.text(resource.audio == null ? "ui_voice_play" : "ui_voice_play_stop").getString()
                    : ClientBridge.text("ui_media_load", Component.literal(resource.view.origin().getAuthority())).getString();
            graphics.drawString(font, font.plainSubstrByWidth(text, width - 8), x + 4, y + 4, 0xffeeeeff, false);
            if (height >= 28) graphics.drawString(font, font.plainSubstrByWidth(getMessage().getString(), width - 8), x + 4, y + 16, 0xffb7bac9, false);
            return;
        }
        resource.paintFrame();
        var image = resource.image;
        int imageHeight = height >= 32 ? height - 14 : height;
        double scale = (zoom ? 1.8 : 1.0) * Math.min((double) width / image.width(), (double) imageHeight / image.height());
        int iw = Math.max(1, (int) (image.width() * scale));
        int ih = Math.max(1, (int) (image.height() * scale));
        graphics.enableScissor(x, y, x + width, y + imageHeight);
        graphics.blit(RenderPipelines.GUI_TEXTURED, resource.textureId, x + (width - iw) / 2, y + (imageHeight - ih) / 2,
                0, 0, iw, ih, image.width(), image.height(), image.width(), image.height());
        graphics.disableScissor();
        if (imageHeight < height) {
            String key = resource.saving != null ? "ui_media_saving" : resource.saved ? "ui_media_saved"
                    : resource.saveFailed ? "ui_media_save_failed" : "ui_media_save";
            graphics.drawCenteredString(font, font.plainSubstrByWidth(ClientBridge.text(key).getString(), width - 8),
                    x + width / 2, y + imageHeight + 3, 0xffeeeeff);
        }
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}

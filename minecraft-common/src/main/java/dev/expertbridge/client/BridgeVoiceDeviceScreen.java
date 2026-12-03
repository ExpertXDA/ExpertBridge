package dev.expertbridge.client;

import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class BridgeVoiceDeviceScreen extends Screen {
    private final Screen parent;
    private VoiceInput.Settings settings;
    private List<VoiceInput.Device> devices = List.of();
    private Button device;
    private Button mode;
    private Button threshold;
    private Button gain;
    private Button measure;
    private Button output;
    private int panelWidth;
    private volatile long testGeneration;
    private volatile VoiceInput testInput;
    private volatile int level;
    private volatile boolean testFailed;
    private volatile boolean testing;

    BridgeVoiceDeviceScreen(Screen parent) {
        super(ClientBridge.text("media_voice_devices"));
        this.parent = parent;
        settings = ClientMultimedia.inputSettings();
        Thread.startVirtualThread(() -> {
            var choices = VoiceInput.devices();
            net.minecraft.client.Minecraft.getInstance().execute(() -> devices = choices);
        });
    }

    @Override protected void init() {
        panelWidth = Math.min(320, width - 24);
        int left = (width - panelWidth) / 2, half = panelWidth / 2 - 3;
        device = addRenderableWidget(Button.builder(deviceLabel(), button -> nextDevice())
                .bounds(left, 38, panelWidth, 20).build());
        mode = addRenderableWidget(Button.builder(modeLabel(), button -> update(new VoiceInput.Settings(
                settings.device(), !settings.activation(), settings.threshold(), settings.gain())))
                .bounds(left, 62, panelWidth, 20).build());
        threshold = addRenderableWidget(Button.builder(thresholdLabel(), button -> update(new VoiceInput.Settings(
                settings.device(), settings.activation(), settings.threshold() >= 20 ? 1 : settings.threshold() + 1,
                settings.gain()))).bounds(left, 86, panelWidth, 20).build());
        gain = addRenderableWidget(Button.builder(gainLabel(), button -> update(new VoiceInput.Settings(
                settings.device(), settings.activation(), settings.threshold(),
                settings.gain() >= 300 ? 50 : settings.gain() + 25))).bounds(left, 110, panelWidth, 20).build());
        measure = addRenderableWidget(Button.builder(ClientBridge.text("media_mic_test"), button -> beginMicTest())
                .bounds(left, 134, half, 20).build());
        output = addRenderableWidget(Button.builder(ClientBridge.text("media_output_test"), button -> beginOutputTest())
                .bounds(left + half + 6, 134, half, 20).build());
        addRenderableWidget(Button.builder(ClientBridge.text("close"), button -> onClose())
                .bounds(width / 2 - 60, height - 28, 120, 20).build());
        tick();
    }

    @Override public void tick() {
        device.setMessage(deviceLabel());
        device.active = !testing && !devices.isEmpty();
        mode.setMessage(modeLabel());
        threshold.setMessage(thresholdLabel());
        threshold.active = settings.activation();
        gain.setMessage(gainLabel());
        measure.active = output.active = !testing;
    }

    private void nextDevice() {
        int current = -1;
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i).id().equals(settings.device())) {
                current = i;
                break;
            }
        }
        String next = current + 1 >= devices.size() ? "" : devices.get(current + 1).id();
        update(new VoiceInput.Settings(next, settings.activation(), settings.threshold(), settings.gain()));
    }

    private void update(VoiceInput.Settings value) {
        cancelTest();
        settings = value;
        ClientMultimedia.inputSettings(settings);
        tick();
    }

    private Component deviceLabel() {
        Component name = settings.device().isEmpty() ? ClientBridge.text("media_mic_default")
                : devices.stream().filter(candidate -> candidate.id().equals(settings.device())).findFirst()
                        .<Component>map(candidate -> Component.literal(candidate.name()))
                        .orElseGet(() -> ClientBridge.text("media_mic_unavailable"));
        String message = ClientBridge.text("media_mic_device", name).getString();
        return font.width(message) <= panelWidth - 8 ? Component.literal(message)
                : Component.literal(font.plainSubstrByWidth(message, panelWidth - 14) + "…");
    }

    private Component modeLabel() {
        return ClientBridge.text("media_mic_mode", ClientBridge.text(settings.activation() ? "media_mic_activated" : "media_mic_push"));
    }

    private Component thresholdLabel() { return ClientBridge.text("media_mic_threshold", settings.threshold()); }
    private Component gainLabel() { return ClientBridge.text("media_mic_gain", settings.gain()); }

    private long beginTest() {
        testing = true;
        testFailed = false;
        level = 0;
        return ++testGeneration;
    }

    private void beginMicTest() {
        long generation = beginTest();
        var chosen = settings.device();
        Thread.startVirtualThread(() -> {
            try (var input = VoiceInput.open(chosen)) {
                synchronized (this) {
                    if (generation != testGeneration) return;
                    testInput = input;
                }
                for (int i = 0; i < 100 && generation == testGeneration; i++) {
                    byte[] data = input.next();
                    if (data == null) break;
                    if (generation == testGeneration)
                        level = Math.max(level, (int) Math.round(VoiceInput.level(data) * 100));
                }
            } catch (javax.sound.sampled.LineUnavailableException | RuntimeException error) {
                if (generation == testGeneration) testFailed = true;
            } finally {
                synchronized (this) {
                    if (generation == testGeneration) {
                        testInput = null;
                        testing = false;
                    }
                }
            }
        });
    }

    private void beginOutputTest() {
        long generation = beginTest();
        String selected = minecraft.options.soundDevice().get();
        Thread.ofPlatform().daemon().name("ExpertBridge output test").start(() -> {
            try (var playback = new MultimediaPlayback(selected)) {
                for (int frame = 0; frame < 12 && generation == testGeneration; frame++) {
                    var data = new short[640];
                    for (int i = 0; i < 320; i++) {
                        short sample = (short) (3500 * Math.sin((frame * 320 + i) * (2 * Math.PI * 660 / 16_000)));
                        data[i * 2] = data[i * 2 + 1] = sample;
                    }
                    playback.submit(data);
                }
                TimeUnit.MILLISECONDS.sleep(90);
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException error) {
                if (generation == testGeneration) testFailed = true;
            } finally {
                if (generation == testGeneration) testing = false;
            }
        });
    }

    private synchronized void cancelTest() {
        testGeneration++;
        testing = false;
        var input = testInput;
        testInput = null;
        if (input != null) Thread.startVirtualThread(input::close);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 15, 0xffffffff);
        if (testFailed)
            graphics.drawCenteredString(font, ClientBridge.text("media_voice_test_failed"), width / 2, 161, 0xffffaaaa);
        else
            graphics.drawCenteredString(font, ClientBridge.text("media_mic_level", level), width / 2, 161, 0xffcccccc);
    }

    @Override public void removed() { cancelTest(); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}

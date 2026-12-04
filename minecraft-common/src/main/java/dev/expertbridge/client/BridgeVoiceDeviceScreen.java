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
    private Button noise;
    private Button echo;
    private Button automaticGain;
    private Button measure;
    private Button output;
    private int panelWidth;
    private int titleY;
    private int statusY;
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
        int spacing = Math.clamp((height - 16) / 8, 12, 24);
        int buttonHeight = spacing - 4;
        titleY = Math.max(5, (height - spacing * 8) / 2);
        int first = titleY + spacing;
        int right = left + half + 6;
        device = addRenderableWidget(Button.builder(deviceLabel(), button -> nextDevice())
                .bounds(left, first, panelWidth, buttonHeight).build());
        mode = addRenderableWidget(Button.builder(modeLabel(), button -> update(new VoiceInput.Settings(
                settings.device(), !settings.activation(), settings.threshold(), settings.gain(), settings.processing())))
                .bounds(left, first + spacing, half, buttonHeight).build());
        threshold = addRenderableWidget(Button.builder(thresholdLabel(), button -> update(new VoiceInput.Settings(
                settings.device(), settings.activation(), settings.threshold() >= 20 ? 1 : settings.threshold() + 1,
                settings.gain(), settings.processing()))).bounds(right, first + spacing, half, buttonHeight).build());
        gain = addRenderableWidget(Button.builder(gainLabel(), button -> update(new VoiceInput.Settings(
                settings.device(), settings.activation(), settings.threshold(),
                settings.gain() >= 300 ? 50 : settings.gain() + 25, settings.processing())))
                .bounds(left, first + spacing * 2, half, buttonHeight).build());
        automaticGain = addRenderableWidget(Button.builder(Component.empty(), button -> {
            var options = settings.processing();
            setProcessing(options.noiseSuppression(), options.echoCancellation(), !options.automaticGain());
        }).bounds(right, first + spacing * 2, half, buttonHeight).build());
        noise = addRenderableWidget(Button.builder(Component.empty(), button -> {
            var options = settings.processing();
            setProcessing(!options.noiseSuppression(), options.echoCancellation(), options.automaticGain());
        }).bounds(left, first + spacing * 3, half, buttonHeight).build());
        echo = addRenderableWidget(Button.builder(Component.empty(), button -> {
            var options = settings.processing();
            setProcessing(options.noiseSuppression(), !options.echoCancellation(), options.automaticGain());
        }).bounds(right, first + spacing * 3, half, buttonHeight).build());
        measure = addRenderableWidget(Button.builder(ClientBridge.text("media_mic_test"), button -> beginMicTest())
                .bounds(left, first + spacing * 4, half, buttonHeight).build());
        output = addRenderableWidget(Button.builder(ClientBridge.text("media_output_test"), button -> beginOutputTest())
                .bounds(right, first + spacing * 4, half, buttonHeight).build());
        statusY = first + spacing * 5 + (spacing - 9) / 2;
        addRenderableWidget(Button.builder(ClientBridge.text("close"), button -> onClose())
                .bounds(width / 2 - 60, first + spacing * 6, 120, buttonHeight).build());
        tick();
    }

    @Override public void tick() {
        device.setMessage(deviceLabel());
        device.active = !testing && !devices.isEmpty();
        mode.setMessage(modeLabel());
        threshold.setMessage(thresholdLabel());
        threshold.active = settings.activation();
        gain.setMessage(gainLabel());
        var processing = settings.processing();
        noise.setMessage(state("media_mic_noise", processing.noiseSuppression()));
        echo.setMessage(state("media_mic_echo", processing.echoCancellation()));
        automaticGain.setMessage(state("media_mic_auto_gain", processing.automaticGain()));
        measure.active = output.active = !testing;
    }

    private static Component state(String setting, boolean value) {
        return ClientBridge.text(setting, ClientBridge.text(value ? "media_on" : "media_off"));
    }

    private void setProcessing(boolean noiseSuppression, boolean echoCancellation, boolean automaticGain) {
        update(new VoiceInput.Settings(settings.device(), settings.activation(), settings.threshold(), settings.gain(),
                new VoiceProcessing.Options(noiseSuppression, echoCancellation, automaticGain)));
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
        update(new VoiceInput.Settings(next, settings.activation(), settings.threshold(), settings.gain(), settings.processing()));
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
        graphics.drawCenteredString(font, title, width / 2, titleY, 0xffffffff);
        if (testFailed)
            graphics.drawCenteredString(font, ClientBridge.text("media_voice_test_failed"), width / 2, statusY, 0xffffaaaa);
        else if (ClientMultimedia.processingFailed())
            graphics.drawCenteredString(font, ClientBridge.text("media_mic_processing_failed"), width / 2, statusY, 0xffffaaaa);
        else
            graphics.drawCenteredString(font, ClientBridge.text("media_mic_level", level), width / 2, statusY, 0xffcccccc);
    }

    @Override public void removed() { cancelTest(); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}

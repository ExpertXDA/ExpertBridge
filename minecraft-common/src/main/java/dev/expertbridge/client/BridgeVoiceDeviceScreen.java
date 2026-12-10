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
    private List<VoiceInput.Device> devices;
    private Button device;
    private Button mode;
    private Button threshold;
    private Button gain;
    private BridgeButton noise;
    private BridgeButton echo;
    private BridgeButton automaticGain;
    private Button measure;
    private Button output;
    private Button outputDevice;
    private Button localMic;
    private int panelWidth;
    private int titleY;
    private int panelBottom;
    private int statusY;
    private boolean hasMicResult;
    private volatile long testGeneration;
    private volatile VoiceInput testInput;
    private volatile int level;
    private volatile boolean testFailed;
    private volatile boolean testing;

    BridgeVoiceDeviceScreen(Screen parent) {
        super(ClientBridge.text("media_voice_devices"));
        this.parent = parent;
        settings = ClientMultimedia.inputSettings();
        Thread.startVirtualThread(this::detectDevices);
    }

    private void detectDevices() {
        List<VoiceInput.Device> choices;
        try {
            choices = VoiceInput.devices();
        } catch (RuntimeException unsupported) {
            choices = List.of();
        }
        var result = choices;
        net.minecraft.client.Minecraft.getInstance().execute(() -> devices = result);
    }

    @Override protected void init() {
        panelWidth = Math.min(320, width - 24);
        int left = (width - panelWidth) / 2, half = panelWidth / 2 - 3;
        int spacing = Math.clamp((height - 18) / 9, 12, 20);
        int buttonHeight = spacing - 2;
        titleY = Math.max(5, (height - spacing * 9) / 2);
        int first = titleY + spacing;
        panelBottom = titleY + spacing * 9;
        int right = left + half + 6;
        device = button(deviceLabel(), left, first, panelWidth, buttonHeight, b -> nextDevice());
        mode = button(modeLabel(), left, first + spacing, half, buttonHeight, b -> update(new VoiceInput.Settings(
                settings.device(), !settings.activation(), settings.threshold(), settings.gain(), settings.processing())));
        threshold = button(thresholdLabel(), right, first + spacing, half, buttonHeight, b -> update(new VoiceInput.Settings(
                settings.device(), settings.activation(), settings.threshold() >= 20 ? 1 : settings.threshold() + 1,
                settings.gain(), settings.processing())));
        gain = button(gainLabel(), left, first + spacing * 2, half, buttonHeight, b -> update(new VoiceInput.Settings(
                settings.device(), settings.activation(), settings.threshold(),
                settings.gain() >= 300 ? 50 : settings.gain() + 25, settings.processing())));
        automaticGain = button(Component.empty(), right, first + spacing * 2, half, buttonHeight, b -> {
            var options = settings.processing();
            setProcessing(options.noiseSuppression(), options.echoCancellation(), !options.automaticGain());
        });
        noise = button(Component.empty(), left, first + spacing * 3, half, buttonHeight, b -> {
            var options = settings.processing();
            setProcessing(!options.noiseSuppression(), options.echoCancellation(), options.automaticGain());
        });
        echo = button(Component.empty(), right, first + spacing * 3, half, buttonHeight, b -> {
            var options = settings.processing();
            setProcessing(options.noiseSuppression(), !options.echoCancellation(), options.automaticGain());
        });
        outputDevice = button(outputDeviceLabel(), left, first + spacing * 4, panelWidth, buttonHeight, b -> nextOutputDevice());
        measure = button(ClientBridge.text("media_mic_test"), left, first + spacing * 5, half, buttonHeight, b -> beginMicTest());
        output = button(ClientBridge.text("media_output_test"), right, first + spacing * 5, half, buttonHeight, b -> beginOutputTest());
        statusY = first + spacing * 6 + (spacing - 9) / 2;
        localMic = button(Component.empty(), left, first + spacing * 7, half, buttonHeight,
                b -> ClientMultimedia.microphone(!ClientMultimedia.microphone()));
        button(ClientBridge.text("close"), right, first + spacing * 7, half, buttonHeight, b -> onClose());
        tick();
    }

    private BridgeButton button(Component label, int x, int y, int w, int h, Button.OnPress press) {
        var button = new BridgeButton(x, y, w, h, label, BridgeMultimediaScreen.SETTINGS_THEME.interactive(), press);
        button.flat(true);
        button.presentation(BridgeMultimediaScreen.SETTINGS_STYLE, false, false);
        return addRenderableWidget(button);
    }

    @Override public void tick() {
        device.setMessage(deviceLabel());
        device.active = !testing && devices != null && !devices.isEmpty();
        mode.setMessage(modeLabel());
        threshold.setMessage(thresholdLabel());
        threshold.active = settings.activation();
        gain.setMessage(gainLabel());
        var processing = settings.processing();
        setToggle(noise, "media_mic_noise", processing.noiseSuppression());
        setToggle(echo, "media_mic_echo", processing.echoCancellation());
        setToggle(automaticGain, "media_mic_auto_gain", processing.automaticGain());
        measure.active = output.active = !testing;
        outputDevice.active = !testing;
        outputDevice.setMessage(outputDeviceLabel());
        localMic.active = !testing && (settings.device().isEmpty() || devices != null
                && devices.stream().anyMatch(device -> device.id().equals(settings.device())));
        localMic.setMessage(ClientBridge.text(ClientMultimedia.microphone() ? "media_input_on" : "media_input_off"));
    }

    private static void setToggle(BridgeButton button, String setting, boolean value) {
        button.setMessage(ClientBridge.text(setting, ClientBridge.text(value ? "media_on" : "media_off")));
        button.presentation(BridgeMultimediaScreen.SETTINGS_STYLE, value, false);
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
        ClientMultimedia.microphone(false);
        update(new VoiceInput.Settings(next, settings.activation(), settings.threshold(), settings.gain(), settings.processing()));
    }

    private void nextOutputDevice() {
        List<String> devices = minecraft.getSoundManager().getAvailableSoundDevices();
        var option = minecraft.options.soundDevice();
        int next = devices.indexOf(option.get()) + 1;
        option.set(next < devices.size() ? devices.get(next) : "");
        minecraft.options.save();
    }

    private Component outputDeviceLabel() {
        String selection = minecraft.options.soundDevice().get();
        var name = selection.isEmpty() ? ClientBridge.text("media_mic_default") : Component.literal(selection);
        String label = ClientBridge.text("media_output_device", name).getString();
        return font.width(label) <= panelWidth - 8 ? Component.literal(label)
                : Component.literal(font.plainSubstrByWidth(label, panelWidth - 14) + "…");
    }

    private void update(VoiceInput.Settings value) {
        cancelTest();
        hasMicResult = false;
        settings = value;
        ClientMultimedia.inputSettings(settings);
        tick();
    }

    private Component deviceLabel() {
        Component name = devices == null ? ClientBridge.text("media_mic_detecting")
                : settings.device().isEmpty() ? ClientBridge.text("media_mic_default")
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
        hasMicResult = true;
        long generation = beginTest();
        var chosen = settings.device();
        Thread.startVirtualThread(() -> {
            try (var input = VoiceInput.open(chosen)) {
                synchronized (this) {
                    if (generation != testGeneration) return;
                    testInput = input;
                }
                for (int i = 0; i < 100 && generation == testGeneration; i++) {
                    byte[] data = input.nextRaw();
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
        hasMicResult = false;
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
        var theme = BridgeMultimediaScreen.SETTINGS_THEME;
        int left = (width - panelWidth) / 2 - 6, right = left + panelWidth + 12;
        graphics.fill(0, 0, width, height, 0x66070e16);
        graphics.fill(left, titleY - 5, right, panelBottom, theme.background());
        graphics.fill(left, titleY - 5, right, titleY + 12, theme.panel());
        graphics.fill(left, titleY + 12, right, titleY + 13, theme.border());
        graphics.drawString(font, title, left + 8, titleY, theme.text(), false);
        super.render(graphics, mouseX, mouseY, delta);
        if (testFailed)
            graphics.drawCenteredString(font, ClientBridge.text("media_voice_test_failed"), width / 2, statusY, theme.error());
        else if (ClientMultimedia.processingFailed())
            graphics.drawCenteredString(font, ClientBridge.text("media_mic_processing_failed"), width / 2, statusY, theme.error());
        else if (hasMicResult)
            graphics.drawCenteredString(font, ClientBridge.text("media_mic_level", level), width / 2, statusY, theme.muted());
    }

    @Override public void removed() { cancelTest(); }
    RemoteUiScreen remoteParent() { return parent instanceof RemoteUiScreen remote ? remote : null; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}

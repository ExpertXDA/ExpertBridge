package dev.expertbridge.client;

import dev.expertbridge.api.Cinematics;
import dev.expertbridge.core.CinematicWire;
import dev.expertbridge.core.Wire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/** Evaluates viewer-local effects on the last confirmed server tick. */
public final class ClientCinematics {
    private static final long CLOCK_TIMEOUT = 5000;
    private static final int MAX_SOUNDS = 12;
    private static final int MAX_PARTICLES = 512;
    private static final int PARTICLES_PER_TICK = 72;
    private static final Map<UUID, Live> live = new LinkedHashMap<>();
    private static long confirmedTick = -1, confirmedAt;
    private static boolean announced, optionalEnabled, reducedMotion;
    private static ClientLevel level;
    private static int particles, sounds;

    private static final class Live {
        final CinematicWire.Start packet;
        final Map<Integer, SimpleSoundInstance> audio = new HashMap<>();
        final Map<Integer, List<Particle>> emitters = new HashMap<>();
        final Map<Integer, Integer> lastPhase = new HashMap<>();
        final boolean[] attemptedAudio;
        final long receivedAt;

        private Live(CinematicWire.Start packet) {
            this.packet = packet;
            attemptedAudio = new boolean[packet.cues().size()];
            receivedAt = ClientBridge.now();
        }
    }

    private ClientCinematics() {}

    public static void reset() {
        clear();
        announced = false;
        confirmedTick = -1;
        confirmedAt = 0;
        level = null;
    }

    static void announce() {
        if (!ClientBridge.active()) return;
        optionalEnabled = ClientUiPreferences.enabled(ClientUiPreferences.Option.OPTIONAL_CINEMATICS);
        reducedMotion = ClientUiPreferences.enabled(ClientUiPreferences.Option.REDUCE_MOTION);
        ClientBridge.send(new Wire.CinematicData(CinematicWire.encode(
                new CinematicWire.Features(ClientBridge.epoch(), Cinematics.VERSION, optionalEnabled, reducedMotion))));
        announced = true;
    }

    static void receive(byte[] payload) {
        if (!ClientBridge.active()) return;
        try {
            var message = CinematicWire.decode(payload);
            if (message.epoch() != ClientBridge.epoch()) return;
            switch (message) {
                case CinematicWire.Start start -> {
                    var current = Minecraft.getInstance().level;
                    if ((start.optional() && !optionalEnabled) || !matchesLevel(current, start))
                        return;
                    observeLevel(current);
                    if (live.containsKey(start.id()) || live.size() >= Cinematics.MAX_VIEWER_RUNS) return;
                    live.put(start.id(), new Live(start));
                }
                case CinematicWire.Pulse pulse -> {
                    if (pulse.tick() <= confirmedTick) return;
                    confirmedTick = pulse.tick();
                    confirmedAt = ClientBridge.now();
                }
                case CinematicWire.Stop stop -> {
                    var run = live.remove(stop.id());
                    if (run != null) retire(run);
                }
                case CinematicWire.Features ignored -> { }
            }
        } catch (IllegalArgumentException invalid) {
            ClientBridge.recordError("Invalid cinematic frame");
        }
    }

    private static boolean matchesLevel(ClientLevel current, CinematicWire.Start packet) {
        return current != null && current.dimension().identifier().toString().equals(packet.dimension());
    }

    static void tick(Minecraft minecraft) {
        if (!ClientBridge.active()) return;
        if (announced && (optionalEnabled != ClientUiPreferences.enabled(ClientUiPreferences.Option.OPTIONAL_CINEMATICS)
                || reducedMotion != ClientUiPreferences.enabled(ClientUiPreferences.Option.REDUCE_MOTION))) announce();
        observeLevel(minecraft.level);
        if (level == null || minecraft.player == null) return;
        long now = ClientBridge.now();
        int remaining = PARTICLES_PER_TICK;
        for (var iterator = live.values().iterator(); iterator.hasNext(); ) {
            var run = iterator.next();
            if (confirmedTick < 0 || now - confirmedAt > CLOCK_TIMEOUT) {
                if (now - run.receivedAt > CLOCK_TIMEOUT) {
                    iterator.remove();
                    retire(run);
                }
                continue;
            }
            long age = confirmedTick - run.packet.startTick();
            if (age >= run.packet.length() || run.packet.optional() && !optionalEnabled) {
                iterator.remove();
                retire(run);
                continue;
            }
            if (age < 0) continue;
            for (int i = 0; i < run.packet.cues().size(); i++) {
                var cue = run.packet.cues().get(i);
                long offset = age - cue.at();
                if (offset >= cue.length()) {
                    removeParticles(run.emitters.remove(i));
                    stopAudio(run.audio.remove(i));
                } else if (offset >= 0) {
                    if (cue instanceof Cinematics.Audio audio) {
                        if (!run.attemptedAudio[i]) {
                            run.attemptedAudio[i] = true;
                            if (audio.loop() || offset <= 3) playAudio(minecraft, run, i, audio);
                        }
                    } else if (cue instanceof Cinematics.Particles emitter) {
                        if (reducedMotion) {
                            removeParticles(run.emitters.remove(i));
                        } else {
                            remaining -= emit(minecraft, run, i, emitter, (int) offset, remaining);
                        }
                    }
                }
            }
        }
    }

    private static void playAudio(Minecraft minecraft, Live run, int index, Cinematics.Audio audio) {
        if (sounds >= MAX_SOUNDS || audio.volume() == 0) return;
        var channel = audio.channel() == Cinematics.Channel.MUSIC ? SoundSource.MUSIC : SoundSource.AMBIENT;
        var sound = new SimpleSoundInstance(Identifier.parse(audio.sound()), channel, audio.volume(), audio.pitch(),
                SoundInstance.createUnseededRandom(), audio.loop(), 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        minecraft.getSoundManager().play(sound);
        run.audio.put(index, sound);
        sounds++;
    }

    private static int emit(Minecraft minecraft, Live run, int index, Cinematics.Particles cue, int offset, int budget) {
        var handles = run.emitters.computeIfAbsent(index, ignored -> new ArrayList<>());
        int before = handles.size();
        handles.removeIf(particle -> !particle.isAlive());
        particles -= before - handles.size();
        int phase = offset / cue.cadence();
        if (run.lastPhase.getOrDefault(index, -1) == phase) return 0;
        run.lastPhase.put(index, phase);
        int count = Math.min(cue.count(), Math.min(budget, MAX_PARTICLES - particles));
        if (count < 1 || minecraft.player.distanceToSqr(cue.origin().x(), cue.origin().y(), cue.origin().z()) > 96 * 96)
            return 0;
        var dust = new DustParticleOptions(cue.color() & 0x00ffffff, cue.scale());
        double progress = (double) offset / cue.length();
        for (int i = 0; i < count; i++) {
            double fraction = i / (double) count;
            double angle = (fraction + (cue.shape() == Cinematics.ParticleShape.SPIRAL ? progress * 2 : 0)) * Math.TAU;
            double y = switch (cue.shape()) {
                case RING -> cue.height() * progress;
                case SPIRAL, COLUMN -> cue.height() * fraction;
            };
            double radius = cue.shape() == Cinematics.ParticleShape.COLUMN ? cue.radius() * .25 : cue.radius();
            var point = cue.origin();
            var particle = minecraft.particleEngine.createParticle(dust,
                    point.x() + Math.cos(angle) * radius, point.y() + y, point.z() + Math.sin(angle) * radius,
                    0, 0, 0);
            if (particle != null) {
                handles.add(particle);
                particles++;
            }
        }
        return count;
    }

    private static void retire(Live run) {
        for (var sound : run.audio.values()) stopAudio(sound);
        for (var handles : run.emitters.values()) removeParticles(handles);
        run.audio.clear();
        run.emitters.clear();
    }

    private static void stopAudio(SimpleSoundInstance sound) {
        if (sound == null) return;
        Minecraft.getInstance().getSoundManager().stop(sound);
        sounds--;
    }

    private static void removeParticles(List<Particle> handles) {
        if (handles == null) return;
        for (var particle : handles) particle.remove();
        particles -= handles.size();
    }

    private static void clear() {
        for (var run : live.values()) retire(run);
        live.clear();
    }

    private static void observeLevel(ClientLevel current) {
        if (level == current) return;
        clear();
        level = current;
    }

    private static double time() {
        long age = ClientBridge.now() - confirmedAt;
        return confirmedTick < 0 || age > CLOCK_TIMEOUT ? -1
                : confirmedTick + Math.clamp(age / 50.0, 0, .98);
    }

    public static void render(GuiGraphics graphics) {
        var minecraft = Minecraft.getInstance();
        if (live.isEmpty() || minecraft.options.hideGui || minecraft.screen != null || minecraft.player == null) return;
        double tick = time();
        if (tick < 0) return;
        if (!reducedMotion) {
            for (var run : live.values()) {
                if (!visible(run)) continue;
                for (var cue : run.packet.cues()) {
                    if (!(cue instanceof Cinematics.Screen screen)) continue;
                    double age = tick - run.packet.startTick() - screen.at();
                    if (age >= 0 && age < screen.length()) {
                        int color = color(screen.from(), screen.to(), age, screen.length(), screen.transition());
                        if ((color >>> 24) > 0) graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), color);
                    }
                }
            }
        }
        int row = 0;
        for (var run : live.values()) {
            if (!visible(run)) continue;
            for (var cue : run.packet.cues()) {
                if (!(cue instanceof Cinematics.Caption caption)) continue;
                double age = tick - run.packet.startTick() - caption.at();
                if (age < 0 || age >= caption.length() || row >= 3) continue;
                drawCaption(graphics, minecraft, caption, age, row++);
            }
        }
    }

    private static void drawCaption(GuiGraphics graphics, Minecraft minecraft, Cinematics.Caption caption,
                                    double age, int row) {
        double intensity = reducedMotion ? 1 : caption.transition().envelope(age, caption.length());
        int alpha = (int) (255 * intensity);
        if (alpha < 8) return;
        var font = minecraft.font;
        int movement = !reducedMotion && caption.transition() == Cinematics.Transition.SLIDE_UP
                ? (int) Math.round((1 - intensity) * 9) : 0;
        int limit = Math.max(1, graphics.guiWidth() - 24);
        var lines = font.split(Component.literal(caption.text()), limit);
        int lineCount = Math.min(3, lines.size());
        int y = Math.clamp(graphics.guiHeight() * caption.screenY() / 100 + movement + 12 * row,
                0, Math.max(0, graphics.guiHeight() - 12 * lineCount));
        for (int i = 0; i < lineCount; i++, y += 12) {
            var line = lines.get(i);
            int width = font.width(line), x = (graphics.guiWidth() - width) / 2;
            graphics.fill(x - 4, y - 2, x + width + 4, y + 10, (alpha * 3 / 5) << 24);
            graphics.drawString(font, line, x, y, alpha << 24 | caption.color() & 0x00ffffff);
        }
    }

    /** Blends only the rendered sky color for this frame. */
    public static int skyColor(int base) {
        if (reducedMotion || live.isEmpty()) return base;
        double tick = time();
        if (tick < 0) return base;
        for (var run : live.values()) {
            if (!visible(run)) continue;
            for (var cue : run.packet.cues()) {
                if (!(cue instanceof Cinematics.Environment environment)) continue;
                double age = tick - run.packet.startTick() - environment.at();
                if (age < 0 || age >= environment.length()) continue;
                int overlay = color(environment.from(), environment.to(), age,
                        environment.length(), environment.transition());
                base = mix(base, 0xff000000 | overlay & 0x00ffffff, (overlay >>> 24) / 255.0);
            }
        }
        return base;
    }

    public static void tintAtmosphere(org.joml.Vector4f color) {
        if (reducedMotion || live.isEmpty()) return;
        int base = 0xff000000
                | (Math.round(Math.clamp(color.x, 0, 1) * 255) << 16)
                | (Math.round(Math.clamp(color.y, 0, 1) * 255) << 8)
                | Math.round(Math.clamp(color.z, 0, 1) * 255);
        int tinted = skyColor(base);
        if (tinted == base) return;
        color.x = (tinted >>> 16 & 255) / 255f;
        color.y = (tinted >>> 8 & 255) / 255f;
        color.z = (tinted & 255) / 255f;
    }

    private static boolean visible(Live run) {
        return matchesLevel(Minecraft.getInstance().level, run.packet) && (!run.packet.optional() || optionalEnabled);
    }

    private static int color(int from, int to, double age, int length, Cinematics.Transition transition) {
        int mixed = mix(from, to, transition == Cinematics.Transition.CUT ? 1 : age / length);
        return (int) ((mixed >>> 24) * transition.envelope(age, length)) << 24 | mixed & 0x00ffffff;
    }

    private static int mix(int from, int to, double ratio) {
        int mixed = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 255;
            int b = to >>> shift & 255;
            mixed |= (int) Math.round(a + (b - a) * ratio) << shift;
        }
        return mixed;
    }
}

package dev.expertbridge.client;

import dev.expertbridge.api.Visuals.Cue;
import dev.expertbridge.api.Visuals.CueShape;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

import java.util.ArrayDeque;
import java.util.Random;

/** Cosmetic presets. No player input, entity interaction or packet is produced. */
final class ClientVisualCues {
    private static final int MAX_ACTIVE = 64;
    private static final ArrayDeque<Live> active = new ArrayDeque<>();
    static long received, sounds, particleSteps;

    private static final class Live {
        final ClientLevel level;
        final Cue cue;
        final long received;
        final double phase;
        final DustParticleOptions dust;
        int lastStep = -1;

        Live(ClientLevel level, Cue cue, long received) {
            this.level = level;
            this.cue = cue;
            this.received = received;
            phase = new Random(cue.seed()).nextDouble() * Math.TAU;
            dust = new DustParticleOptions(cue.rgb(), .8f);
        }

        void draw(int step, double progress) {
            int count =
                    switch (cue.shape()) {
                        case ACCEPT -> 20;
                        case RELEASE -> 28;
                        case IMPACT -> 32;
                    };
            double radius =
                    switch (cue.shape()) {
                        case ACCEPT -> cue.radius() * (5.0 / 9 + progress * 2.0 / 3);
                        case RELEASE -> .4 + progress * 1.5;
                        case IMPACT -> cue.radius() * (.2 + .8 * progress);
                    };
            var origin = cue.origin();
            for (int point = 0; point < count; point++) {
                double angle = phase + point * Math.TAU / count;
                level.addParticle(
                        dust,
                        origin.x() + Math.cos(angle) * radius,
                        origin.y() + .1 + (cue.shape() == CueShape.ACCEPT ? progress * .2 : 0),
                        origin.z() + Math.sin(angle) * radius,
                        0,
                        0,
                        0);
            }
            if (step == 0) {
                Random random = new Random(cue.seed());
                for (int point = 0; point < 8; point++) {
                    level.addParticle(
                            dust,
                            origin.x() + random.nextDouble(-.35, .35),
                            origin.y() + random.nextDouble(.1, 1.2),
                            origin.z() + random.nextDouble(-.35, .35),
                            0,
                            0,
                            0);
                }
            }
        }
    }

    static void receive(ClientLevel level, Cue cue, long now) {
        if (level == null || !level.dimension().identifier().toString().equals(cue.dimension()))
            return;
        received++;
        if (!cue.sound().isEmpty() && cue.volume() > 0) {
            var sound = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse(cue.sound()));
            var origin = cue.origin();
            if (sound != null) {
                level.playLocalSound(
                        origin.x(),
                        origin.y(),
                        origin.z(),
                        sound,
                        SoundSource.PLAYERS,
                        cue.volume(),
                        cue.pitch(),
                        false);
                sounds++;
            }
        }
        if (active.size() == MAX_ACTIVE) active.removeFirst();
        active.addLast(new Live(level, cue, now));
    }

    static void tick(ClientLevel level, long now) {
        for (var iterator = active.iterator(); iterator.hasNext(); ) {
            var live = iterator.next();
            long age = now - live.received;
            if (live.level != level || age >= live.cue.durationMillis()) {
                iterator.remove();
                continue;
            }
            int interval = live.cue.shape() == CueShape.IMPACT ? 100 : 50;
            int step = (int) (age / interval);
            if (step == live.lastStep) continue;
            live.lastStep = step;
            live.draw(step, (double) step * interval / live.cue.durationMillis());
            particleSteps++;
        }
    }

    static void clear() {
        active.clear();
        received = sounds = particleSteps = 0;
    }
}

package dev.expertbridge.core;

import dev.expertbridge.api.Animations.Clip;

/** Registered clip version retained while an existing playback still references it. */
final class AnimationAsset {
    final Clip clip;
    final String hash;
    final byte[] data;
    int playing;
    boolean registered = true;

    AnimationAsset(Clip clip, byte[] data) {
        this.clip = clip;
        this.hash = AnimationWire.hash(data);
        this.data = data;
    }
}

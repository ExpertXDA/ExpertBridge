package dev.expertbridge.client;

import dev.expertbridge.api.Animations.Kind;
import dev.expertbridge.core.AnimationWire.Actor;
import dev.expertbridge.core.PlayerVisualIdentity;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** Keeps remote targets strict while allowing the local avatar's server profile alias. */
final class AnimationActorIdentity {
    private AnimationActorIdentity() {}

    static boolean matches(Entity candidate, Actor actor) {
        var target = actor.binding().entityUuid();
        if (target.equals(candidate.getUUID())) return true;
        var client = Minecraft.getInstance();
        // The caller already checked the world and looked up the exact entity ID. A profile
        // alias is valid only for our current local player, never for another entity or an NPC.
        if (actor.kind() != Kind.PLAYER || candidate != client.player) return false;
        String name = client.player.getGameProfile().name();
        var connection = client.getConnection();
        var info = connection == null ? null : connection.getPlayerInfoIgnoreCase(name);
        return PlayerVisualIdentity.matchesLocal(
                candidate.getUUID(), name, info == null ? null : info.getProfile().id(), target);
    }
}

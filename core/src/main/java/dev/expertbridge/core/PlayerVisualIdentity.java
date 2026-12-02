package dev.expertbridge.core;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Profile aliases used only to attach server visuals to the local player's avatar. */
public final class PlayerVisualIdentity {
    private PlayerVisualIdentity() {}

    public static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public static boolean matchesLocal(
            UUID clientProfile, String name, UUID serverProfile, UUID target) {
        return target != null
                && (target.equals(clientProfile)
                        || target.equals(serverProfile)
                        || name != null && !name.isEmpty() && target.equals(offline(name)));
    }
}

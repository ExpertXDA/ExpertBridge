package dev.expertbridge.api;

import java.util.UUID;

/**
 * Entry point for Bridge services on the owning server thread.
 * Close listener registrations when the consumer is disabled.
 */
public interface ExpertBridgeApi extends BridgeInput, BridgeClients {
    default boolean hasMultimedia() { return false; }
    default Multimedia multimedia() { throw new UnsupportedOperationException("Multimedia unavailable on this adapter"); }

    default boolean hasActionPicks(){return false;}
    default ActionPicks actionPicks(){throw new UnsupportedOperationException("Action picks unavailable");}
    default boolean hasSceneButtons(){return false;}
    default SceneButtons sceneButtons(){throw new UnsupportedOperationException("Scene buttons unavailable");}
    default boolean hasActorCollisions(){return false;}
    default ActorCollisions actorCollisions(){throw new UnsupportedOperationException("Actor collisions unavailable");}

    default BridgeInput input() {
        return this;
    }

    default BridgeClients clients() {
        return this;
    }

    default boolean hasAnimations() {
        return false;
    }

    default Animations animations() {
        throw new UnsupportedOperationException("Animation service unavailable on this adapter");
    }

    default boolean hasItemStores() {
        return false;
    }

    default ItemStores itemStores() {
        throw new UnsupportedOperationException("Item storage adapter unavailable");
    }

    default boolean hasUis() {
        return false;
    }

    default Uis uis() {
        throw new UnsupportedOperationException("UI service unavailable on this adapter");
    }

    default Visuals visuals() {
        throw new UnsupportedOperationException("Client rendering API unavailable");
    }

    default boolean hasWorldVisuals() { return false; }

    default WorldVisuals worldVisuals() {
        throw new UnsupportedOperationException("World primitive renderer unavailable");
    }

    default boolean hasPhysics() { return false; }
    default Physics physics() { throw new UnsupportedOperationException("Physics unavailable on this adapter"); }
    default boolean hasResourceProfiles() { return false; }
    default ResourceProfiles resourceProfiles() { throw new UnsupportedOperationException("Resource profiles unavailable on this adapter"); }

    default boolean hasClientNotices() { return false; }
    default ClientNotices clientNotices() {
        throw new UnsupportedOperationException("Client chat notices unavailable");
    }

    default boolean hasSceneMedia(){return false;}
    default SceneMedia sceneMedia(){throw new UnsupportedOperationException("Scene media unavailable");}

    default boolean hasCinematics() { return false; }
    default Cinematics cinematics() { throw new UnsupportedOperationException("Cinematics unavailable"); }

    default boolean hasCameras() { return false; }
    default Cameras cameras() { throw new UnsupportedOperationException("Camera service unavailable"); }

    default boolean hasActorControl() { return false; }
    default ActorControl actorControl() { throw new UnsupportedOperationException("Actor control unavailable"); }

    default boolean hasAvatarConstraints(){return false;}
    default AvatarConstraints avatarConstraints(){throw new UnsupportedOperationException("Avatar peer constraints unavailable");}
    default boolean hasAvatarFreeTouches(){return false;}
    default AvatarFreeTouches avatarFreeTouches(){throw new UnsupportedOperationException("Free touches unavailable");}
    default boolean hasAvatarContacts() { return false; }
    default AvatarContacts avatarContacts() { throw new UnsupportedOperationException("Avatar contact service unavailable"); }

    default boolean hasAvatars() { return false; }
    default Avatars avatars() { throw new UnsupportedOperationException("Avatar service unavailable"); }

    record SessionEvent(
            UUID player, ClientState state, long epoch, String backend, boolean connected) {
        public SessionEvent(UUID player, ClientState state, long epoch, String backend) {
            this(player, state, epoch, backend, true);
        }
    }
}

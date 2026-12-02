package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.nio.ByteBuffer;
import java.util.*;
import org.junit.jupiter.api.Test;

class RemoteWorldGatewayTest {
    @Test void worldCapabilityRequiresAuthenticatedActiveCurrentEpochAndMatchingNativeFormat() {
        var f = new Fixture();
        assertTrue(f.remote.hasWorldVisuals());
        assertFalse(f.remote.worldVisuals().ready(f.player));
        f.version(1, new Wire.WorldFeatures(7,1,WorldVisuals.NATIVE_FORMAT));
        assertFalse(f.remote.worldVisuals().ready(f.player));
        f.active(2,7);
        f.version(3,new Wire.WorldFeatures(6,1,WorldVisuals.NATIVE_FORMAT));
        assertFalse(f.remote.worldVisuals().ready(f.player));
        f.version(4,new Wire.WorldFeatures(7,1,"minecraft:wrong"));
        assertFalse(f.remote.worldVisuals().ready(f.player));
        byte[] valid = f.frame(InternalWire.VERSION, UUID.randomUUID(),5,
                Wire.encode(new Wire.WorldFeatures(7,1,WorldVisuals.NATIVE_FORMAT)));
        f.remote.receive(f.player,valid);
        assertFalse(f.remote.worldVisuals().ready(f.player));
        f.version(6,new Wire.WorldFeatures(7,1,WorldVisuals.NATIVE_FORMAT));
        assertTrue(f.remote.worldVisuals().ready(f.player));
        f.active(7,8);
        assertFalse(f.remote.worldVisuals().ready(f.player));
        f.version(8,new Wire.WorldFeatures(8,1,WorldVisuals.NATIVE_FORMAT));
        assertTrue(f.remote.worldVisuals().ready(f.player));
        f.remote.quit(f.player);
        assertFalse(f.remote.worldVisuals().ready(f.player));
    }

    @Test void actualAuthenticatedProxyNackReturnsToTheOriginalBackendFrameExactlyOnce() {
        var f = new Fixture();
        f.active(1,7);
        f.version(2,new Wire.WorldFeatures(7,1,WorldVisuals.NATIVE_FORMAT));
        UUID scope = UUID.randomUUID();
        List<Failure> failures = new ArrayList<>();
        f.remote.worldVisuals().onFailure(failures::add);
        assertTrue(f.remote.worldVisuals().submit(f.player,new Frame(scope,3,94,"minecraft:overworld",false,
                List.of(new Particle(new byte[]{1})),List.of(),List.of(),6000)));
        f.remote.tick();
        var fragment = f.sent.stream().filter(packet->packet.kind()==InternalWire.WORLD)
                .map(packet->WorldWire.decode(packet.payload()).message())
                .filter(WorldWire.Fragment.class::isInstance).map(WorldWire.Fragment.class::cast)
                .filter(packet->packet.kind()==WorldWire.Kind.FRAME).findFirst().orElseThrow();
        byte[] nack = WorldWire.encode(new WorldWire.Envelope(7,1,1000,
                new WorldWire.Feedback(fragment.ticket(),null,"",false,"native-rejected")));
        f.remote.receive(f.player,f.frame(InternalWire.WORLD,UUID.randomUUID(),3,nack));
        assertTrue(failures.isEmpty());
        byte[] authenticated = f.frame(InternalWire.WORLD,f.token,4,nack);
        f.remote.receive(f.player,authenticated);
        f.remote.receive(f.player,authenticated);
        assertEquals(1,failures.size());
        assertEquals(scope,failures.getFirst().scope());
        assertEquals(3,failures.getFirst().generation());
        assertEquals(94,failures.getFirst().ticket());
        assertEquals("native-rejected",failures.getFirst().reason());
    }

    private static final class Fixture {
        final UUID player = UUID.randomUUID(), token = UUID.randomUUID();
        final InternalWire wire = new InternalWire(Base64.getEncoder().encodeToString(new byte[32]),"one");
        final List<InternalWire.Frame> sent = new ArrayList<>();
        final RemoteApi remote = new RemoteApi("one",Base64.getEncoder().encodeToString(new byte[32]),
                (viewer,bytes)->sent.add(wire.decode(bytes)),error->{throw error;});
        Fixture() {
            remote.join(player);
            UUID challenge = sent.getFirst().token();
            byte[] nonce = ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits()).putLong(challenge.getLeastSignificantBits()).array();
            remote.receive(player,frame(InternalWire.SYNC,token,0,nonce));
        }
        byte[] frame(int kind,UUID auth,long sequence,byte[] payload) {
            return wire.encode(new InternalWire.Frame(kind,player,auth,sequence,payload));
        }
        void active(long sequence,long epoch) {
            byte[] body = ByteBuffer.allocate(11).put((byte)ClientState.ACTIVE.ordinal()).putLong(epoch).put((byte)0).put((byte)0).array();
            remote.receive(player,frame(InternalWire.STATE,token,sequence,body));
        }
        void version(long sequence,Wire.Packet packet) {
            remote.receive(player,frame(InternalWire.VERSION,token,sequence,Wire.encode(packet)));
        }
    }
}

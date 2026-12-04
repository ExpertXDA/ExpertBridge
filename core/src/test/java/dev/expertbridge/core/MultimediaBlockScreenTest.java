package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultimediaBlockScreenTest {
    private static final Multimedia.BlockScreen WALL = new Multimedia.BlockScreen(
            "minecraft:overworld", 8, 50, -9, Multimedia.ScreenFace.NORTH, 3, 2, .1875);

    @Test
    void placementsFollowVideoReceiveGrantsAndOwnerCleanup() {
        try (var router = new MultimediaRouter(ignored -> { }, error -> { throw error; })) {
            UUID allowed = UUID.randomUUID(), withheld = UUID.randomUUID();
            var receiver = new Viewer();
            var publisher = new Viewer();
            router.connect(allowed, Multimedia.Medium.VIDEO, receiver);
            router.connect(withheld, Multimedia.Medium.VIDEO, publisher);
            var owner = router.owner("test");
            var channel = owner.open(new Multimedia.Policy(Multimedia.Format.JPEG,
                    Multimedia.Routing.DIRECT, Multimedia.Category.PRESENTATION, 0, 1));
            channel.access(allowed, new Multimedia.Access(false, true));
            channel.access(withheld, new Multimedia.Access(true, false));
            var source = channel.source();
            var screen = channel.screen(WALL, source.id());
            var expected = new MultimediaData.Screen(channel.id(), screen.id(), source.id(), WALL);
            assertEquals(List.of(expected), receiver.last());
            assertTrue(publisher.last().isEmpty());
            var joined = new Viewer();
            router.connect(allowed, Multimedia.Medium.VIDEO, joined);
            assertEquals(List.of(expected), joined.last());
            channel.access(allowed, Multimedia.Access.NONE);
            assertTrue(joined.last().isEmpty());
            channel.access(allowed, new Multimedia.Access(false, true));
            assertEquals(List.of(expected), joined.last());
            screen.close();
            assertTrue(joined.last().isEmpty());
            channel.screen(WALL, null);
            assertEquals(1, joined.last().size());
            owner.close();
            assertTrue(joined.last().isEmpty());
        }
    }

    @Test
    void blockScreenSnapshotsRoundTripAndRejectExcessEntries() throws IOException {
        var screen = new MultimediaData.Screen(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), WALL);
        var second = new MultimediaData.Screen(screen.channel(), UUID.randomUUID(), null, WALL);
        var bytes = new ByteArrayOutputStream();
        MultimediaData.writeScreens(new DataOutputStream(bytes), List.of(screen, second));
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertEquals(MultimediaData.BLOCK_SCREENS, in.readUnsignedByte());
            assertEquals(List.of(screen, second), MultimediaData.readScreens(in));
            assertEquals(0, in.available());
        }
        try (var oversized = new DataInputStream(new ByteArrayInputStream(new byte[] {33}))) {
            assertThrows(IOException.class, () -> MultimediaData.readScreens(oversized));
        }
    }

    private static final class Viewer implements MultimediaRouter.Endpoint {
        final List<List<MultimediaData.Screen>> snapshots = new ArrayList<>();

        @Override public Multimedia.Provider provider() { return Multimedia.Provider.NATIVE; }
        @Override public void offer(MultimediaRouter.Delivery value) { }
        @Override public void grant(UUID channel, Multimedia.Access access, Multimedia.Format format) { }
        @Override public void blockScreens(List<MultimediaData.Screen> screens) { snapshots.add(screens); }

        List<MultimediaData.Screen> last() { return snapshots.getLast(); }
    }
}

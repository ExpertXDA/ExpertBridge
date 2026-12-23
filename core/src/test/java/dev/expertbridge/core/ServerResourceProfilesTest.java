package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.PreparedResourceBundle;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.ResourceProfiles.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerResourceProfilesTest {
    private static final ActionId PROFILE = id("startup");
    private static final ActionId BUNDLE = id("gui");
    private static final ActionId VANILLA = id("pack");
    private final UUID viewer = UUID.randomUUID();
    private final AtomicLong clock = new AtomicLong();
    private final AtomicReference<ServerResourceProfiles.Session> session =
            new AtomicReference<>(new ServerResourceProfiles.Session(13, "lobby", true));
    private final List<VisualWire.Operation> operations = new ArrayList<>();
    private final ServerVisuals visuals = new ServerVisuals(id -> true, (id, payload) -> {
        if (Wire.decode(payload) instanceof Wire.VisualBatch batch)
            for (byte[] frame : batch.frames()) operations.add(VisualWire.decode(frame).operation());
    }, clock::get);
    private final ServerResourceProfiles profiles = new ServerResourceProfiles(id -> session.get(), visuals,
            new ServerWorldVisuals(id -> true, (id, payload) -> {}, clock::get), () -> null, clock::get,
            error -> fail("Profile callback threw", error));
    private final Provider owner = profiles.provider("test");

    @Test void exactVanillaAndNativeResidencyAreIndependent() {
        var archive = PreparedResourceBundle.prepare(new byte[]{1, 2, 3});
        var pack = pack('a');
        var entries = List.of(entry(BUNDLE, new Bundle("test", archive), true, VANILLA),
                entry(VANILLA, pack, false));
        owner.publish(new Profile(PROFILE, 1, entries));
        var events = new ArrayList<CatalogReady>();
        profiles.onReady(events::add);
        visuals.negotiate(viewer, 13, 15);
        owner.prepare(viewer, PROFILE);
        profiles.tick();
        owner.packOffered(viewer, pack);
        owner.packResult(viewer, new OrdinaryPack(pack.uuid(), "b".repeat(40)), true);
        visuals.resourceReady(viewer, 13, "test", archive.hash(), true);
        profiles.tick();
        assertTrue(visuals.resourceReady(viewer, "test", archive.hash()));
        assertEquals(Stage.PREPARING, owner.status(viewer, PROFILE).stage());
        assertTrue(events.isEmpty());

        visuals.catalogReady(viewer, new Wire.ResourceCatalog(13, "test", archive.hash(), 1));
        var waiting = owner.status(viewer, PROFILE);
        assertEquals(ItemState.WAITING, waiting.entries().get(BUNDLE));
        owner.packResult(viewer, pack, true);
        profiles.tick();
        profiles.tick();
        var ready = owner.status(viewer, PROFILE);
        assertEquals(Stage.READY, ready.stage());
        assertEquals(ItemState.READY, ready.entries().get(BUNDLE));
        assertEquals(ItemState.WAITING, waiting.entries().get(BUNDLE));
        assertEquals(List.of(new CatalogReady(viewer, PROFILE, 1, owner.generation(), 13, "lobby")), events);
    }

    @Test void closingLastProfileRejectsLateAckAndReleasesTheExactBundle() {
        var archive = PreparedResourceBundle.prepare(new byte[]{1, 2, 3});
        owner.publish(new Profile(PROFILE, 1, List.of(entry(BUNDLE, new Bundle("test", archive), true))));
        visuals.negotiate(viewer, 13, Visuals.VERSION);
        owner.prepare(viewer, PROFILE);
        profiles.tick();
        visuals.tick();
        assertTrue(operations.stream().anyMatch(VisualWire.ResourceChunk.class::isInstance));

        owner.close();
        visuals.snapshot(viewer);
        visuals.resourceReady(viewer, 13, "test", archive.hash(), true);
        assertFalse(visuals.resourceReady(viewer, "test", archive.hash()));
        assertFalse(visuals.resourceStatus(viewer).containsKey("test"));
        visuals.tick();
        assertEquals(List.of(new VisualWire.ResourceRelease("test", archive.hash())),
                operations.stream().filter(VisualWire.ResourceRelease.class::isInstance).toList());
    }

    @Test void sharingAndDirectInstallationRetainTheBundleUntilTheirOwnLifecycleEnds() {
        var archive = PreparedResourceBundle.prepare(new byte[]{1, 2, 3});
        var bundle = new Bundle("test", archive);
        var second = id("second");
        owner.publish(new Profile(PROFILE, 1, List.of(entry(BUNDLE, bundle, true))));
        owner.publish(new Profile(second, 1, List.of(entry(BUNDLE, bundle, true))));
        visuals.negotiate(viewer, 13, Visuals.VERSION);
        owner.prepare(viewer, PROFILE);
        profiles.tick();
        visuals.resourceReady(viewer, 13, "test", archive.hash(), true);
        visuals.catalogReady(viewer, new Wire.ResourceCatalog(13, "test", archive.hash(), 1));

        owner.prepare(viewer, second);
        owner.release(viewer, PROFILE);
        assertTrue(visuals.resourceReady(viewer, "test", archive.hash()));
        assertTrue(visuals.installPreparedResourceBundle(viewer, "test", archive));
        owner.close();
        visuals.tick();
        assertTrue(visuals.resourceReady(viewer, "test", archive.hash()));
        assertFalse(operations.stream().anyMatch(VisualWire.ResourceRelease.class::isInstance));
    }

    @Test void replacingAProfileKeepsTheSameReadyArchiveWithoutAnotherTransfer() {
        var archive = PreparedResourceBundle.prepare(new byte[]{1, 2, 3});
        var entries = List.of(entry(BUNDLE, new Bundle("test", archive), true));
        owner.publish(new Profile(PROFILE, 1, entries));
        visuals.negotiate(viewer, 13, Visuals.VERSION);
        owner.prepare(viewer, PROFILE);
        profiles.tick();
        visuals.tick();
        operations.clear();
        visuals.resourceReady(viewer, 13, "test", archive.hash(), true);
        visuals.catalogReady(viewer, new Wire.ResourceCatalog(13, "test", archive.hash(), 1));
        owner.publish(new Profile(PROFILE, 2, entries));
        profiles.tick();
        visuals.tick();
        assertEquals(Stage.READY, owner.status(viewer, PROFILE).stage());
        assertTrue(operations.stream().noneMatch(operation -> operation instanceof VisualWire.ResourceRelease
                || operation instanceof VisualWire.ResourceChunk || operation instanceof VisualWire.ResourceReference));
    }

    @Test void revisionEpochAndOwnerAreValidatedIndependently() {
        var pack = pack('a');
        owner.publish(new Profile(PROFILE, 1, List.of(entry(VANILLA, pack, true))));
        owner.prepare(viewer, PROFILE);
        owner.packOffered(viewer, pack);
        owner.packResult(viewer, pack, true);
        assertEquals(Stage.READY, owner.status(viewer, PROFILE).stage());

        var second = new OrdinaryPack(pack.uuid(), "b".repeat(40));
        owner.publish(new Profile(PROFILE, 2, List.of(entry(VANILLA, second, true))));
        assertEquals(2, owner.status(viewer, PROFILE).revision());
        assertEquals(Stage.PREPARING, owner.status(viewer, PROFILE).stage());
        owner.packOffered(viewer, second);
        session.set(new ServerResourceProfiles.Session(14, "survival", true));
        owner.packResult(viewer, second, true);
        assertEquals(Stage.PREPARING, owner.prepare(viewer, PROFILE).stage());
        assertThrows(IllegalArgumentException.class, () -> owner.publish(
                new Profile(PROFILE, 2, List.of(entry(VANILLA, second, true)))));

        owner.close();
        var next = profiles.provider("test");
        assertTrue(next.generation() > owner.generation());
        assertThrows(IllegalStateException.class, () -> owner.packResult(viewer, second, true));
        assertEquals(Stage.COLLECTING, next.prepare(viewer, PROFILE).stage());
    }

    @Test void graphOwnershipCyclesAndWatchdog() {
        var pack = pack('c');
        assertThrows(IllegalArgumentException.class, () -> owner.publish(new Profile(PROFILE, 1,
                List.of(entry(BUNDLE, pack, true, VANILLA), entry(VANILLA, pack, true, BUNDLE)))));
        assertThrows(IllegalArgumentException.class, () -> owner.publish(new Profile(PROFILE, 1,
                List.of(entry(BUNDLE, pack, true, VANILLA)))));
        assertThrows(IllegalArgumentException.class, () -> owner.publish(new Profile(PROFILE, 1,
                List.of(entry(new ActionId("other:pack"), pack, true)))));
        owner.publish(new Profile(PROFILE, 1, List.of(entry(VANILLA, pack, true))));
        owner.prepare(viewer, PROFILE);
        clock.set(180_001);
        profiles.tick();
        assertEquals(Stage.FALLBACK, owner.status(viewer, PROFILE).stage());
    }

    @Test void realProgressExtendsIdleButLateAcknowledgementCannotReviveAnExpiredRevision() {
        profiles.configureTimeouts(1_000, 2_500);
        var a = pack('a');
        var b = pack('b');
        var c = pack('c');
        var d = pack('d');
        var fourth = id("fourth");
        var entries = List.of(entry(VANILLA, a, true), entry(BUNDLE, b, true),
                entry(id("third"), c, true), entry(fourth, d, true));
        owner.publish(new Profile(PROFILE, 1, entries));
        var events = new ArrayList<CatalogReady>();
        profiles.onReady(events::add);
        owner.prepare(viewer, PROFILE);
        for (var pack : List.of(a, b, c, d)) owner.packOffered(viewer, pack);
        clock.set(800);
        owner.packResult(viewer, a, true);
        profiles.tick();
        clock.set(1_600);
        owner.packResult(viewer, b, true);
        profiles.tick();
        clock.set(2_400);
        owner.packResult(viewer, c, true);
        assertEquals(Stage.PREPARING, owner.status(viewer, PROFILE).stage());
        clock.set(2_501);
        owner.packResult(viewer, d, true);
        profiles.tick();
        assertEquals(Stage.FALLBACK, owner.prepare(viewer, PROFILE).stage());
        assertTrue(events.isEmpty());

        owner.publish(new Profile(PROFILE, 2, entries));
        profiles.tick();
        assertEquals(Stage.READY, owner.status(viewer, PROFILE).stage());
        assertEquals(List.of(2L), events.stream().map(CatalogReady::revision).toList());
    }

    @Test void optionalFailureStaysLocalAndConflictingArchivesAreRejected() {
        var mandatory = pack('d');
        var optional = pack('e');
        var optionalId = id("decoration");
        owner.publish(new Profile(PROFILE, 1, List.of(entry(VANILLA, mandatory, true),
                entry(optionalId, optional, false))));
        owner.prepare(viewer, PROFILE);
        owner.packOffered(viewer, optional);
        owner.packResult(viewer, optional, false);
        owner.packOffered(viewer, mandatory);
        owner.packResult(viewer, mandatory, true);
        assertEquals(Stage.READY, owner.status(viewer, PROFILE).stage());
        assertEquals(ItemState.REJECTED, owner.status(viewer, PROFILE).entries().get(optionalId));

        var a = new Bundle("test", PreparedResourceBundle.prepare(new byte[]{1}));
        var b = new Bundle("test", PreparedResourceBundle.prepare(new byte[]{2}));
        owner.publish(new Profile(PROFILE, 2, List.of(entry(BUNDLE, a, true))));
        assertThrows(IllegalArgumentException.class, () -> owner.publish(new Profile(id("second"), 1,
                List.of(entry(BUNDLE, b, true)))));
        owner.publish(new Profile(PROFILE, 3, List.of(entry(BUNDLE, b, true))));
        assertEquals(3, owner.status(viewer, PROFILE).revision());
    }

    @Test void sealedCatalogWaitsForTheSelectedProfilesAndTheirExactSession() {
        var second = new ActionId("effects:viewer/lux");
        var catalog = id("initial");
        var other = profiles.provider("effects");
        var events = new ArrayList<CatalogReady>();
        profiles.onReady(event -> { if (event.profile().equals(catalog)) events.add(event); });
        var firstPack = pack('a');
        var secondPack = pack('b');
        owner.publish(new Profile(PROFILE, 1, List.of(entry(VANILLA, firstPack, true))));
        assertEquals(Stage.COLLECTING, owner.selectCatalog(viewer, catalog, List.of(PROFILE, second)).stage());
        owner.prepare(viewer, PROFILE);
        owner.packOffered(viewer, firstPack);
        owner.packResult(viewer, firstPack, true);
        profiles.tick();
        assertTrue(events.isEmpty());
        var effectPack = new ActionId("effects:pack");
        other.publish(new Profile(second, 1, List.of(entry(effectPack, secondPack, true))));
        other.packOffered(viewer, secondPack);
        other.packResult(viewer, secondPack, true);
        assertEquals(Stage.PREPARING, owner.catalogStatus(viewer, catalog).stage());
        other.prepare(viewer, second);
        assertEquals(Stage.PREPARING, owner.catalogStatus(viewer, catalog).stage());
        profiles.tick();
        var first = owner.catalogStatus(viewer, catalog);
        assertEquals(Stage.READY, first.stage());
        profiles.tick();
        assertEquals(List.of(new CatalogReady(viewer, catalog, first.revision(), owner.generation(), 13, "lobby")), events);

        other.packResult(viewer, secondPack, false);
        assertEquals(Stage.FALLBACK, owner.catalogStatus(viewer, catalog).stage());
        other.publish(new Profile(second, 2, List.of(entry(effectPack, secondPack, true))));
        other.packOffered(viewer, secondPack);
        other.packResult(viewer, secondPack, true);
        profiles.tick();
        assertTrue(owner.catalogStatus(viewer, catalog).revision() > first.revision());
        assertEquals(2, events.size());

        session.set(new ServerResourceProfiles.Session(14, "survival", true));
        assertEquals(Stage.COLLECTING, owner.catalogStatus(viewer, catalog).stage());
        assertEquals(Stage.PREPARING, owner.selectCatalog(viewer, catalog, List.of(PROFILE, second)).stage());
        profiles.tick();
        assertEquals(2, events.size());
    }

    @Test void lateFirstDeclarationCannotReviveAnExpiredCatalog() {
        profiles.configureTimeouts(1_000, 2_000);
        var catalog = id("initial");
        var selection = List.of(PROFILE);
        assertEquals(Stage.COLLECTING, owner.selectCatalog(viewer, catalog, selection).stage());
        clock.set(2_001);
        var resource = pack('a');
        owner.publish(new Profile(PROFILE, 1, List.of(entry(VANILLA, resource, true))));
        owner.prepare(viewer, PROFILE);
        owner.packOffered(viewer, resource);
        owner.packResult(viewer, resource, true);
        profiles.tick();
        assertEquals(Stage.FALLBACK, owner.catalogStatus(viewer, catalog).stage());
        owner.publish(new Profile(PROFILE, 2, List.of(entry(VANILLA, resource, true))));
        profiles.tick();
        assertEquals(Stage.READY, owner.catalogStatus(viewer, catalog).stage());

        owner.releaseCatalog(viewer, catalog);
        assertEquals(Stage.COLLECTING, owner.catalogStatus(viewer, catalog).stage());
        assertEquals(Stage.READY, owner.status(viewer, PROFILE).stage());
    }

    private static ActionId id(String path) { return new ActionId("test:" + path); }
    private static OrdinaryPack pack(char digest) {
        return new OrdinaryPack(UUID.randomUUID(), String.valueOf(digest).repeat(40));
    }
    private static Entry entry(ActionId id, Artifact artifact, boolean required, ActionId... dependencies) {
        return new Entry(id, artifact, List.of(dependencies), required, 0, 0, 0);
    }
}

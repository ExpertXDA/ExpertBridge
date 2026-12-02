package dev.expertbridge.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Owner-thread coordination of a finite resource graph for one Bridge backend session. */
public interface ResourceProfiles {
    enum Stage { COLLECTING, PREPARING, READY, FALLBACK }
    enum CatalogFailure { NONE, INACTIVE_SESSION, CAPACITY, COMPONENT_FALLBACK, WATCHDOG }
    enum ItemState { WAITING, READY, REJECTED }
    enum VisualKind { DEFINITION, MESH, MATERIAL, CLIP }

    sealed interface Artifact permits OrdinaryPack, Bundle, VisualAsset, AudioBank, Program, Module {}

    /** The offer and result use vanilla Minecraft semantics. This is the identity of that offer. */
    record OrdinaryPack(UUID uuid, String sha1) implements Artifact {
        public OrdinaryPack {
            Objects.requireNonNull(uuid);
            digest(sha1, 40);
        }
    }

    record Bundle(String namespace, PreparedResourceBundle archive) implements Artifact {
        public Bundle {
            requireNamespace(namespace);
            Objects.requireNonNull(archive);
        }
    }

    record VisualAsset(VisualKind kind, ActionId asset, String sha256) implements Artifact {
        public VisualAsset {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(asset);
            digest(sha256, 64);
        }
    }

    record AudioBank(String namespace, String sha256) implements Artifact {
        public AudioBank {
            requireNamespace(namespace);
            digest(sha256, 64);
        }
    }

    record Program(ActionId program, String sha256) implements Artifact {
        public Program {
            Objects.requireNonNull(program);
            digest(sha256, 64);
        }
    }

    record Module(Physics.Owner owner, Physics.Kernel kernel) implements Artifact {
        public Module {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(kernel);
            digest(kernel.sha256(), 64);
        }
    }

    record Entry(ActionId id, Artifact artifact, List<ActionId> dependencies, boolean required,
                 long transferBytes, long cpuBytes, long gpuBytes) {
        public Entry {
            Objects.requireNonNull(id);
            Objects.requireNonNull(artifact);
            dependencies = List.copyOf(dependencies);
            if (dependencies.size() > 32 || transferBytes < 0 || cpuBytes < 0 || gpuBytes < 0)
                throw new IllegalArgumentException("Invalid resource entry limits");
        }
    }

    record Profile(ActionId id, long revision, List<Entry> entries) {
        public Profile {
            Objects.requireNonNull(id);
            entries = List.copyOf(entries);
            if (revision < 1 || entries.isEmpty() || entries.size() > 1024)
                throw new IllegalArgumentException("Invalid resource profile limits");
        }
    }

    record Status(ActionId profile, long revision, long ownerGeneration, long epoch, String backend,
                  Stage stage, Map<ActionId, ItemState> entries) {
        public Status {
            entries = Map.copyOf(entries);
        }
    }

    /** This event identifies one exact profile and is only emitted after every required path is ready. */
    record CatalogReady(UUID viewer, ActionId profile, long revision, long ownerGeneration,
                        long epoch, String backend) {}

    record Component(long revision, long ownerGeneration, Stage stage) {}

    /** The sealed selection of profiles for this viewer and backend session. */
    record CatalogStatus(ActionId catalog, long revision, long ownerGeneration, long epoch, String backend,
                         Stage stage, CatalogFailure failure, Map<ActionId, Component> components) {
        public CatalogStatus { components = Map.copyOf(components); }
    }

    interface Provider extends AutoCloseable {
        long generation();
        void publish(Profile profile);
        /** Starts or continues bounded preparation for this viewer and exact current profile revision. */
        Status prepare(UUID viewer, ActionId profile);
        /** Current status, without starting preparation. */
        Status status(UUID viewer, ActionId profile);
        /** Release this viewer's preparation of this profile. Active visuals keep their own leases. */
        void release(UUID viewer, ActionId profile);
        /** Remove the declared revision and release all its viewer preparations. */
        void withdraw(ActionId profile);
        /** Call immediately before the ordinary Minecraft offer, on the owner thread. */
        void packOffered(UUID viewer, OrdinaryPack pack);
        /** Call on the matching terminal vanilla result. true means SUCCESSFULLY_LOADED. */
        void packResult(UUID viewer, OrdinaryPack pack, boolean applied);
        /** Seal the expected profile IDs. Their publishers continue to own all preparation and leases. */
        default CatalogStatus selectCatalog(UUID viewer, ActionId catalog, List<ActionId> profiles) {
            throw new UnsupportedOperationException("Session catalogs unavailable");
        }
        /** Status of the current exact selection. Missing declarations stay in COLLECTING. */
        default CatalogStatus catalogStatus(UUID viewer, ActionId catalog) {
            throw new UnsupportedOperationException("Session catalogs unavailable");
        }
        default void releaseCatalog(UUID viewer, ActionId catalog) {}
        @Override void close();
    }

    Provider provider(String namespace);
    default boolean hasSessionCatalogs() { return false; }
    Subscription onReady(java.util.function.Consumer<CatalogReady> listener);

    private static void digest(String value, int digits) {
        if (value == null || value.length() != digits || !value.matches("[a-f0-9]+"))
            throw new IllegalArgumentException("Invalid resource digest");
    }

    private static void requireNamespace(String value) {
        if (value == null || !value.matches("[a-z0-9_.-]{1,64}"))
            throw new IllegalArgumentException("Invalid resource namespace");
    }
}

package dev.expertbridge.client;

import dev.expertbridge.mixin.TextureManagerAccess;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.ResourceManager;

/** Bounded session-only GUI resources received through the encrypted bundle channel. */
public final class ClientResourcePacks {
    public static final String CAPABILITY = "resources.gui.v1";
    public interface StagedChange {
        boolean publish();
        void rollback();
    }
    public interface Coordination {
        CompletableFuture<Void> stage(StagedChange change);
        CollectionWindow open();
        void expectVanilla(UUID pack);
        default boolean supportsNativePackBatches() { return false; }
        default void sealVanillaBatch(Set<UUID> packs) {}
        default void showProgress(String id, String stage, long completed, long total) {}
        default void hideProgress(String id) {}
    }
    public interface CollectionWindow {
        void progress();
        void close();
    }
    private static final Map<String, Map<Identifier, byte[]>> packs = new LinkedHashMap<>();
    private static final Map<String, String> mounted = new HashMap<>();
    private static final Set<String> ready = new HashSet<>();
    private static final ClientResourceReloadGuard reloads = new ClientResourceReloadGuard();
    private static CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);
    private static long generation;
    private static long releaseRevision, refreshedRevision;
    private static boolean releaseRefreshQueued, nativeDisconnectUnmounted;
    private static int queued;
    private static Coordination coordinator;
    private static CollectionWindow initialEnrollment;
    private record Plan(String hash, CollectionWindow window) {}
    private record Loading(String hash, String stage, long completed, long total) {}
    private static final Map<String, Plan> initialPlans = new HashMap<>();
    private static final Map<String, Loading> visibleLoading = new HashMap<>();
    private ClientResourcePacks() {}
    static void connectionOpened() { reloads.connectionOpened(); }
    public static void coordinateWith(Coordination value) {
        coordinator = Objects.requireNonNull(value);
    }
    static void expectVanilla(UUID pack) {
        if (coordinator != null) coordinator.expectVanilla(pack);
    }
    static boolean supportsNativePackBatches() {
        return coordinator != null && coordinator.supportsNativePackBatches();
    }
    static void sealVanillaBatch(List<UUID> packs) {
        if (supportsNativePackBatches()) coordinator.sealVanillaBatch(Set.copyOf(packs));
    }
    static void openInitialEnrollment() {
        if (coordinator == null || initialEnrollment != null) return;
        try { initialEnrollment = coordinator.open(); }
        catch (IllegalStateException unavailable) { /* ERP continues to apply ordinary packs. */ }
    }
    static void sealInitialEnrollment() {
        if (initialEnrollment == null) return;
        initialEnrollment.close();
        initialEnrollment = null;
    }
    static void plan(String namespace, String hash) {
        if (coordinator == null) return;
        Plan previous = initialPlans.get(namespace);
        if (previous != null && previous.hash().equals(hash)) return;
        if (previous != null) previous.window().close();
        if (initialPlans.size() < 8 || previous != null) {
            try { initialPlans.put(namespace, new Plan(hash, coordinator.open())); }
            catch (IllegalStateException unavailable) { initialPlans.remove(namespace); }
            startLoading(namespace, hash, "waiting", 0, -1);
        }
    }

    static void startLoading(String namespace, String hash, String stage, long completed, long total) {
        if (coordinator == null || visibleLoading.size() >= 8 && !visibleLoading.containsKey(namespace)) return;
        updateLoading(namespace, new Loading(hash, stage, completed, total));
    }

    static void showLoading(String namespace, String hash, String stage, long completed, long total) {
        var existing = visibleLoading.get(namespace);
        if (existing != null && hash.equals(existing.hash()))
            updateLoading(namespace, new Loading(hash, stage, completed, total));
    }

    private static void updateLoading(String namespace, Loading status) {
        if (status.equals(visibleLoading.put(namespace, status))) return;
        coordinator.showProgress("expertbridge:" + namespace, status.stage(), status.completed(), status.total());
    }

    static void finishLoading(String namespace, String hash) {
        var existing = visibleLoading.get(namespace);
        if (existing != null && hash.equals(existing.hash())) {
            visibleLoading.remove(namespace);
            coordinator.hideProgress("expertbridge:" + namespace);
        }
    }

    static void progress(String namespace, String hash) {
        Plan pending = initialPlans.get(namespace);
        if (pending != null && pending.hash().equals(hash)) pending.window().progress();
    }

    static void finishPlan(String namespace, String hash) {
        Plan pending = initialPlans.get(namespace);
        if (pending != null && pending.hash().equals(hash)) {
            initialPlans.remove(namespace);
            pending.window().close();
        }
    }
    public static boolean ready(String namespace) { return ready.contains(namespace); }
    public static boolean contains(Identifier id) { return ready(id.getNamespace()) && packs.getOrDefault(id.getNamespace(), Map.of()).containsKey(id); }

    static Map<Identifier, byte[]> prepare(String namespace, Map<String, byte[]> entries) {
        return GuiPackAssets.prepare(namespace, entries);
    }

    static CompletableFuture<Void> install(String namespace, String hash, Map<Identifier,byte[]> assets,
                                           BooleanSupplier active) {
        if (assets.isEmpty() && !packs.containsKey(namespace)) {
            // Mesh and audio bundles do not change the native resource stack.
            finishPlan(namespace, hash);
            return CompletableFuture.completedFuture(null);
        }
        if (!assets.isEmpty()) {
            var nativePacks = Minecraft.getInstance().getResourceManager().listPacks()
                    .filter(pack -> !(pack instanceof MemoryPack)).toList();
            String conflict = isolationConflict(nativePacks, namespace, assets.keySet());
            if (conflict != null) {
                finishPlan(namespace, hash);
                ClientBridge.recordError(conflict + " (" + namespace + ")");
                return CompletableFuture.failedFuture(new IllegalArgumentException(conflict));
            }
        }
        if (coordinator != null) {
            try { return stageInstall(namespace, hash, assets, active); }
            finally { finishPlan(namespace, hash); }
        }
        if(queued>=2) return CompletableFuture.failedFuture(new IllegalStateException("GUI reload queue full"));
        queued++;
        long token=generation;
        tail=tail.handle((v,e)->null).thenComposeAsync(v->{
            if (token != generation || !active.getAsBoolean()) return CompletableFuture.completedFuture(null);
            if (sameAssets(packs.get(namespace), assets)) {
                if (!assets.isEmpty()) mounted.put(namespace, hash);
                return CompletableFuture.completedFuture(null);
            }
            if (!fitsGuiBudget(namespace, assets))
                return CompletableFuture.failedFuture(new IllegalArgumentException("Session GUI budget"));
            if (!reloads.reserve()) return CompletableFuture.failedFuture(new IllegalStateException("Bridge resource reload budget"));
            var client = Minecraft.getInstance();
            var timer = CompletableFuture.delayedExecutor(reloads.delay(System.nanoTime()), TimeUnit.NANOSECONDS, client);
            return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> {
                if (token != generation || !active.getAsBoolean()) return CompletableFuture.completedFuture(null);
                ready.remove(namespace);
                putPack(namespace, hash, assets);
                reloads.started(System.nanoTime());
                return client.reloadResourcePacks();
            }, timer).handleAsync((unused, failure)->{
                if(token==generation && active.getAsBoolean()) {
                    if (failure == null) {
                        reloads.applied();
                        if (!assets.isEmpty() && !sameAssets(packs.get(namespace), assets))
                            return CompletableFuture.<Void>failedFuture(new IllegalStateException("GUI resources were not mounted"));
                        if (!assets.isEmpty()) ready.add(namespace);
                    }
                    else { putPack(namespace, hash, Map.of()); ready.remove(namespace); }
                }
                if(failure==null) return CompletableFuture.<Void>completedFuture(null);
                if(token!=generation || !active.getAsBoolean()) return CompletableFuture.<Void>failedFuture(failure);
                // Flush any partially loaded native resources before reporting failure or starting another install.
                return Minecraft.getInstance().reloadResourcePacks().handle((v2,e2)->{
                    throw new java.util.concurrent.CompletionException(failure);
                }).thenApply(v2 -> (Void)null);
            },client).thenCompose(future->future);
        },Minecraft.getInstance());
        tail=tail.whenCompleteAsync((v,e)->queued--,Minecraft.getInstance());
        return tail;
    }
    private static CompletableFuture<Void> stageInstall(String namespace, String hash, Map<Identifier,byte[]> assets,
                                                        BooleanSupplier active) {
        long session = generation;
        // Report queued native work while the previous stack can still draw the indicator.
        if (!sameAssets(packs.get(namespace), assets)) showLoading(namespace, hash, "apply", 0, -1);
        final class Change implements StagedChange {
            private Map<Identifier,byte[]> previous;
            private String previousHash;
            private boolean wasReady, published;

            @Override
            public boolean publish() {
                if (session != generation || !active.getAsBoolean()) return false;
                previous = packs.get(namespace);
                previousHash = mounted.get(namespace);
                if (sameAssets(previous, assets)) {
                    if (!assets.isEmpty()) mounted.put(namespace, hash);
                    return false;
                }
                if (!fitsGuiBudget(namespace, assets)) {
                    throw new IllegalArgumentException("Session GUI budget");
                }
                if (!reloads.reserve()) throw new IllegalStateException("Bridge resource reload budget");
                wasReady = ready.remove(namespace);
                putPack(namespace, hash, assets);
                published = true;
                showLoading(namespace, hash, "apply", 0, -1);
                return true;
            }

            @Override
            public void rollback() {
                if (!published || session != generation || !active.getAsBoolean()) return;
                putPack(namespace, previousHash, previous == null ? Map.of() : previous);
                if (wasReady) ready.add(namespace);
                else ready.remove(namespace);
            }
        }
        var change = new Change();
        return coordinator.stage(change).thenRun(() -> {
            if (session != generation || !active.getAsBoolean()) return;
            if (change.published) reloads.applied();
            if (!assets.isEmpty() && !sameAssets(packs.get(namespace), assets))
                throw new IllegalStateException("GUI resources were not mounted");
            if (!assets.isEmpty()) ready.add(namespace);
        });
    }

    private static void putPack(String namespace, String hash, Map<Identifier,byte[]> assets) {
        if (assets.isEmpty()) {
            packs.remove(namespace);
            mounted.remove(namespace);
        } else {
            packs.put(namespace, assets);
            mounted.put(namespace, hash);
        }
    }

    static void release(String namespace, String hash) {
        if (!hash.equals(mounted.get(namespace))) return;
        putPack(namespace, hash, Map.of());
        ready.remove(namespace);
        releaseRevision++;
        if (!releaseRefreshQueued) refreshReleasedPacks(generation, 0);
    }

    private static void refreshReleasedPacks(long session, int retries) {
        if (session != generation) return;
        releaseRefreshQueued = true;
        var client = Minecraft.getInstance();
        // Capture the changes at apply time, since more releases can be collected
        // while the preceding native reload is still running.
        final class Refresh implements StagedChange {
            long revision;

            @Override public boolean publish() {
                if (session != generation) return false;
                revision = releaseRevision;
                return true;
            }
            @Override public void rollback() { }
        }
        var refresh = new Refresh();
        CompletableFuture<Void> nativeApply;
        if (coordinator == null) {
            nativeApply = tail = tail.handle((v, e) -> null).thenComposeAsync(v -> refresh.publish()
                    ? client.reloadResourcePacks() : CompletableFuture.completedFuture(null), client);
        } else {
            nativeApply = coordinator.stage(refresh);
        }
        nativeApply.whenCompleteAsync((v, failure) -> {
            if (session != generation) return;
            if (failure == null) {
                refreshedRevision = refresh.revision;
                releaseRefreshQueued = false;
                if (refreshedRevision < releaseRevision) refreshReleasedPacks(session, 0);
                return;
            }
            if (retries >= 2) {
                releaseRefreshQueued = false;
                ClientBridge.recordError("Could not refresh the native stack after releasing a Bridge pack");
                return;
            }
            CompletableFuture.delayedExecutor(1, TimeUnit.SECONDS, client)
                    .execute(() -> refreshReleasedPacks(session, retries + 1));
        }, client);
    }

    private static boolean sameAssets(Map<Identifier,byte[]> previous, Map<Identifier,byte[]> next) {
        if (previous == null) return next.isEmpty();
        return previous.size() == next.size() && next.entrySet().stream()
                .allMatch(entry -> Arrays.equals(previous.get(entry.getKey()), entry.getValue()));
    }

    private static boolean fitsGuiBudget(String namespace, Map<Identifier,byte[]> assets) {
        if (!packs.containsKey(namespace) && packs.size() >= 8) return false;
        long bytes = byteCount(assets), pixels = pixelCount(assets), fonts = fontCount(assets);
        for (var entry : packs.entrySet()) {
            if (entry.getKey().equals(namespace)) continue;
            bytes += byteCount(entry.getValue());
            pixels += pixelCount(entry.getValue());
            fonts += fontCount(entry.getValue());
        }
        return bytes <= 32L * 1024 * 1024 && pixels <= 16_777_216 && fonts <= 8;
    }

    private static long byteCount(Map<Identifier,byte[]> assets) {
        return assets.values().stream().mapToLong(data -> data.length).sum();
    }
    private static long pixelCount(Map<Identifier,byte[]> assets) {
        long total=0;
        for(var e:assets.entrySet()) if(e.getKey().getPath().endsWith(".png")) {
            ByteBuffer b=ByteBuffer.wrap(e.getValue()); total+=(long)b.getInt(16)*b.getInt(20);
        }
        return total;
    }
    private static long fontCount(Map<Identifier,byte[]> assets) { return assets.keySet().stream().filter(id->id.getPath().endsWith(".ttf")).count(); }
    public static void beforeNativeDisconnect() {
        if (!packs.isEmpty() || refreshedRevision < releaseRevision) {
            clearSession();
            nativeDisconnectUnmounted = true;
        }
    }

    private static boolean clearSession() {
        sealInitialEnrollment();
        if (coordinator != null)
            for (String namespace : visibleLoading.keySet()) coordinator.hideProgress("expertbridge:" + namespace);
        visibleLoading.clear();
        initialPlans.values().forEach(plan -> plan.window().close());
        initialPlans.clear();
        boolean changed = !packs.isEmpty() || refreshedRevision < releaseRevision;
        generation++;
        releaseRefreshQueued = false;
        refreshedRevision = releaseRevision = 0;
        packs.clear(); mounted.clear(); ready.clear();
        return changed;
    }

    static void clear() {
        boolean changed = clearSession();
        if (nativeDisconnectUnmounted) {
            nativeDisconnectUnmounted = false;
            // A native server-pack reload may have already dropped the same session assets.
            try (var current = Minecraft.getInstance().getResourceManager().listPacks()) {
                changed |= current.anyMatch(MemoryPack.class::isInstance);
            }
        }
        if (!changed) return;
        if (coordinator != null) {
            coordinator.stage(new StagedChange() {
                @Override public boolean publish() { return true; }
                @Override public void rollback() { }
            });
        } else {
            tail=tail.handle((v,e)->null).thenComposeAsync(v->Minecraft.getInstance().reloadResourcePacks(),Minecraft.getInstance());
        }
    }
    public static List<PackResources> append(List<PackResources> original) {
        if (packs.isEmpty()) return original;
        List<PackResources> out = new ArrayList<>(original);
        for (var entries = packs.entrySet().iterator(); entries.hasNext();) {
            var entry = entries.next();
            String namespace = entry.getKey();
            String conflict = isolationConflict(original, namespace, entry.getValue().keySet());
            if (conflict == null) {
                out.add(new MemoryPack(namespace, entry.getValue()));
                continue;
            }
            entries.remove();
            String hash = mounted.remove(namespace);
            if (ready.remove(namespace)) ClientResourceBundle.guiPackRevoked(namespace, hash);
            ClientBridge.recordError(conflict + " (" + namespace + ")");
        }
        return out;
    }

    public static List<PackResources> appendForReload(List<PackResources> original, ResourceManager previous) {
        var next = append(original);
        var client = Minecraft.getInstance();
        if (client == null || client.getResourceManager() != previous) return next;
        var manager = client.getTextureManager();
        if (manager == null) return next;
        var registered = ((TextureManagerAccess) manager).bridge$registeredTextures();
        // Inspect the existing bindings without lazily loading textures or touching custom texture objects.
        var textures = registered.entrySet().stream()
                .filter(entry -> entry.getValue().getClass() == SimpleTexture.class
                        && ((SimpleTexture) entry.getValue()).resourceId().equals(entry.getKey()))
                .map(Map.Entry::getKey);
        retireMissingTextures(previous, next, textures, manager::release);
        return next;
    }

    static void retireMissingTextures(ResourceManager previous, List<PackResources> next,
                                      Stream<Identifier> textures, Consumer<Identifier> release) {
        Set<PackResources> retired = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> namespaces = new HashSet<>();
        try (var oldPacks = previous.listPacks()) {
            oldPacks.filter(pack -> pack.location().source() == PackSource.SERVER)
                    .filter(pack -> next.stream().noneMatch(replacement -> retainsPack(pack, replacement)))
                    .forEach(pack -> {
                        retired.add(pack);
                        namespaces.addAll(pack.getNamespaces(PackType.CLIENT_RESOURCES));
                    });
        }
        if (retired.isEmpty()) return;
        // Collect first. Releasing a binding mutates TextureManager's registration map.
        textures.filter(id -> namespaces.contains(id.getNamespace()))
                .filter(id -> previous.getResource(id).filter(resource -> retired.contains(resource.source())).isPresent())
                .filter(id -> next.stream().noneMatch(pack -> pack.getResource(PackType.CLIENT_RESOURCES, id) != null))
                .toList().forEach(release);
    }

    private static boolean retainsPack(PackResources old, PackResources next) {
        if (old instanceof MemoryPack previous)
            return next instanceof MemoryPack replacement && previous.namespace().equals(replacement.namespace())
                    && previous.assets() == replacement.assets();
        return next.location().source() == PackSource.SERVER && old.packId().equals(next.packId());
    }
    static String isolationConflict(List<PackResources> original, String namespace, Collection<Identifier> assets) {
        for (PackResources pack : original) {
            if (pack.getNamespaces(PackType.CLIENT_RESOURCES).contains(namespace)) {
                return "GUI namespace already owned by client resources";
            }
            for (Identifier asset : assets) {
                if (pack.getResource(PackType.CLIENT_RESOURCES, asset) != null) {
                    return "GUI asset already owned by client resources";
                }
            }
        }
        return null;
    }
    private record MemoryPack(String namespace,Map<Identifier,byte[]> assets) implements PackResources {
        public IoSupplier<InputStream> getRootResource(String... path) { return null; }
        public IoSupplier<InputStream> getResource(PackType type,Identifier id) { byte[] b=type==PackType.CLIENT_RESOURCES?assets.get(id):null; return b==null?null:()->new ByteArrayInputStream(b); }
        public void listResources(PackType type,String ns,String path,ResourceOutput output) { if(type==PackType.CLIENT_RESOURCES&&namespace.equals(ns)) assets.forEach((id,b)->{ if(id.getPath().startsWith(path+"/") || path.isEmpty())output.accept(id,()->new ByteArrayInputStream(b)); }); }
        public Set<String> getNamespaces(PackType type) { return type==PackType.CLIENT_RESOURCES?Set.of(namespace):Set.of(); }
        public <T>T getMetadataSection(MetadataSectionType<T> type) { return null; }
        public PackLocationInfo location() { return new PackLocationInfo("expertbridge-session/"+namespace,Component.literal("Bridge session resources"),PackSource.SERVER,Optional.empty()); }
        public void close() {} // Native resource manager owns immutable reload snapshots.
    }
}

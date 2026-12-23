package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.*;

/** One window and bounded HUD/inventory presentation grants; item authority belongs to the storage adapter. */
public final class ServerUis implements Uis {
    private static final long DRAFT_ACTIVITY_EXPIRY = 5000;
    private final Thread thread = Thread.currentThread();
    private final Predicate<UUID> active;
    private final BiConsumer<UUID, byte[]> sender;
    private final LongSupplier clock;
    private final Consumer<RuntimeException> errors;
    private final UiOutboundQueue outbound;

    public void tick() {
        check();
        outbound.tick();
        long now = clock.getAsLong();
        for (var entry : List.copyOf(windows.entrySet())) {
            var window = entry.getValue();
            finishDraft(entry.getKey(), window, now);
            if (window.draftScope != null && window.draftExpiry <= now)
                stopDraft(entry.getKey(), window);
        }
        for (var player : List.copyOf(inventoryContexts.keySet()))
            if (supported(player))
                for (var grant :
                        List.copyOf(inventoryGrants.getOrDefault(player, Map.of()).values())) {
                    var view =
                            inventories
                                    .getOrDefault(player, Map.of())
                                    .get(grant.document().template());
                    if (!grant.owner().closed
                            && !inventoryRejected
                                    .getOrDefault(player, Set.of())
                                    .contains(grant.document().template())
                            && (view == null || !view.document.equals(grant.document()))
                            && outbound.canQueue(player, view == null ? new UUID(0, 0) : view.id))
                        grant.owner().inventory(player, grant.document());
                }
    }

    private record InventoryGrant(Registration owner, UiDocument document) {}

    private final Map<UUID, Map<ActionId, InventoryGrant>> inventoryGrants = new HashMap<>();
    private final Map<UUID, Map<ActionId, Window>> inventories = new HashMap<>();
    private final Map<UUID, UUID> inventoryContexts = new HashMap<>();
    private final Map<UUID, Set<ActionId>> inventoryRejected = new HashMap<>();

    private Window window(UUID player, UUID id) {
        var normal = windows.get(player);
        if (normal != null && normal.id.equals(id)) return normal;
        var composer = composers.get(player);
        if (composer != null && composer.id.equals(id)) return composer;
        return inventories.getOrDefault(player, Map.of()).values().stream()
                .filter(w -> w.id.equals(id))
                .findFirst()
                .orElse(null);
    }

    private void closeInventories(UUID player, CloseReason reason) {
        var groups = inventories.remove(player);
        if (groups != null)
            for (var w : groups.values()) {
                outbound.cancel(player, w.id);
                w.owner.notifyClose(player, w, reason);
                if (supported(player))
                    sender.accept(player, Wire.encode(new Wire.UiClose(peers.get(player), w.id)));
            }
    }

    private final Map<UUID, Map<ActionId, Window>> huds = new HashMap<>();
    private final Map<UUID, Long> peers = new HashMap<>();
    private final Map<UUID, Window> windows = new HashMap<>();
    private final Map<UUID, Window> composers = new HashMap<>();
    private final Map<String, Registration> owners = new HashMap<>();
    private final Map<UUID, Integer> schemas = new HashMap<>();

    private static final class Window {
        boolean ready;
        boolean composerOpen;
        long lastReady;
        final Map<Long, Wire.UiResult> results = new LinkedHashMap<>();
        final Deque<ReturnWindow> back = new ArrayDeque<>();
        Registration owner;
        UUID id;
        UiDocument document;
        String draftKey, draftScope;
        long draftExpiry;
        PendingDraft pendingDraft;
        long lastMeasuredPage = -1000, lastMeasuredRange = -1000;
        long revision = 1, actionFloor = 1, sequence = -1, period;
        int bytes, events;

        Window(Registration owner, UUID id, UiDocument doc, long now) {
            this.owner = owner;
            this.id = id;
            document = doc;
            period = now;
        }
    }

    private record PendingDraft(long epoch, long revision, long sequence, String key, String scope,
                                ActionId action, long deadline, CompletableFuture<DraftReply> reply) {}
    private record ReturnWindow(ActionId template, Supplier<Optional<UiDocument>> provider) {}

    public ServerUis(
            Predicate<UUID> active,
            BiConsumer<UUID, byte[]> sender,
            LongSupplier clock,
            Consumer<RuntimeException> errors) {
        this(active,sender,clock,errors,null);
    }
    /** HELD opt-in worker fragment encoding; BridgeServer owns shared preparation shutdown. exact UiWire size admission remains owner-thread; full serialization runs on worker. */
    ServerUis(Predicate<UUID> active,BiConsumer<UUID,byte[]> sender,LongSupplier clock,Consumer<RuntimeException> errors,OutboundPreparation preparation){
        this.active = active;
        this.sender = sender;
        this.clock = clock;
        this.errors = errors;
        this.outbound =
                new UiOutboundQueue(clock, this::supported, player -> peers.get(player), sender,preparation);
    }

    void protectedDispatch(ProtectedDispatch dispatch){check();outbound.protectedDispatch(dispatch);}
    public void closeOutboundPreparation(){check();outbound.closePreparation();}

    private void check() {
        if (Thread.currentThread() != thread)
            throw new IllegalStateException("UI API requires platform server thread");
    }

    public void negotiate(UUID player, long epoch) {
        negotiate(player, epoch, UiDocument.SCHEMA);
    }

    public int negotiate(UUID player, long epoch, int offered) {
        check();
        if (!active.test(player) || offered < UiDocument.MIN_SCHEMA) return 0;
        if (peers.containsKey(player) && peers.get(player) != epoch)
            disable(player, CloseReason.BACKEND_SWITCH);
        int schema =
                Math.max(schemas.getOrDefault(player, 0), Math.min(UiDocument.SCHEMA, offered));
        peers.put(player, epoch);
        schemas.put(player, schema);
        return schema;
    }

    public void disconnect(UUID player) {
        disable(player, CloseReason.DISCONNECT);
        inventoryGrants.remove(player);
        outbound.disconnect(player);
    }

    public void disable(UUID player, CloseReason reason) {
        check();
        peers.remove(player);
        schemas.remove(player);
        inventoryContexts.remove(player);
        inventoryRejected.remove(player);
        outbound.clear(player);
        var w = windows.remove(player);
        var composer = composers.remove(player);
        var groups = huds.remove(player);
        closeInventories(player, reason);
        if (w != null) w.owner.notifyClose(player, w, reason);
        if (composer != null) composer.owner.notifyClose(player, composer, reason);
        if (groups != null)
            for (var group : groups.values()) group.owner.notifyClose(player, group, reason);
        if (reason == CloseReason.BACKEND_SWITCH) inventoryGrants.remove(player);
    }

    public boolean supported(UUID player) {
        check();
        return active.test(player) && peers.containsKey(player);
    }

    public Optional<UiCapabilities> capabilities(UUID player) {
        if (!supported(player)) return Optional.empty();
        var catalog =
                new EnumMap<UiDocument.Surface, Set<UiDocument.Kind>>(UiDocument.Surface.class);
        for (var surface : UiDocument.Surface.values())
            catalog.put(surface, UiSupport.components(surface, schemas.get(player)));
        return Optional.of(
                new UiCapabilities(schemas.get(player), catalog, 1024, 256, 256, UiWire.MAX_BYTES));
    }

    public Owner register(String namespace) {
        check();
        new ActionId(namespace + ":owner");
        if (owners.size() >= 128 || owners.containsKey(namespace))
            throw new IllegalArgumentException("UI owner already registered or limit exceeded");
        var owner = new Registration(namespace);
        owners.put(namespace, owner);
        return owner;
    }

    public void receive(UUID player, Wire.Packet packet) {
        check();
        if (!supported(player)) return;
        if (packet instanceof Wire.UiInventoryOpen open) {
            if (open.epoch() != peers.get(player)
                    || open.context().equals(inventoryContexts.get(player))
                    || !outbound.inventoryOpenAllowed(player)) return;
            inventoryContexts.remove(player);
            closeInventories(player, CloseReason.SCREEN_CHANGED);
            inventoryRejected.remove(player);
            inventoryContexts.put(player, open.context());
            for (var grant : List.copyOf(inventoryGrants.getOrDefault(player, Map.of()).values()))
                if (!grant.owner().closed) grant.owner().inventory(player, grant.document());
            return;
        }
        if (packet instanceof Wire.UiInventoryClose close) {
            if (close.epoch() == peers.get(player)
                    && close.context().equals(inventoryContexts.get(player))) {
                inventoryContexts.remove(player);
                inventoryRejected.remove(player);
                closeInventories(player, CloseReason.CLIENT);
            }
            return;
        }
        UUID requested =
                packet instanceof Wire.UiReady p
                        ? p.session()
                        : packet instanceof Wire.UiAction p
                                ? p.session()
                                : packet instanceof Wire.UiClose p ? p.session() : null;
        var w = requested == null ? null : window(player, requested);
        if (packet instanceof Wire.UiReady ready) {
            if (ready.epoch() != peers.get(player)) return;
            Window target = w;
            if (target == null || !target.id.equals(ready.session()))
                target =
                        huds.getOrDefault(player, Map.of()).values().stream()
                                .filter(g -> g.id.equals(ready.session()))
                                .findFirst()
                                .orElse(null);
            if (target != null
                    && target.revision == ready.revision()
                    && target.lastReady < ready.revision()) {
                target.ready = true;
                target.lastReady = ready.revision();
                target.owner.notifyReady(player, target);
            }
            return;
        }
        if (w == null) {
            if (packet instanceof Wire.UiClose close && close.epoch() == peers.get(player)) {
                var groups = huds.get(player);
                if (groups != null) {
                    var target =
                            groups.values().stream()
                                    .filter(g -> g.id.equals(close.session()))
                                    .findFirst()
                                    .orElse(null);
                    if (target != null) {
                        groups.remove(target.document.template());
                        outbound.cancel(player, target.id);
                        target.owner.notifyClose(player, target, CloseReason.CLIENT);
                    }
                }
            }
            return;
        }
        if (packet instanceof Wire.UiClose c
                && c.epoch() == peers.get(player)
                && c.session().equals(w.id)) {
            if (w.document.surface() == UiDocument.Surface.PLAYER_INVENTORY) {
                inventories.get(player).remove(w.document.template());
                inventoryRejected
                        .computeIfAbsent(player, k -> new HashSet<>())
                        .add(w.document.template());
            } else if (w.document.surface() == UiDocument.Surface.CHAT_COMPOSER) composers.remove(player, w);
            else windows.remove(player, w);
            outbound.cancel(player, w.id);
            w.owner.notifyClose(player, w, CloseReason.CLIENT);
            return;
        }
        if (!(packet instanceof Wire.UiAction action)
                || action.epoch() != peers.get(player)
                || !action.session().equals(w.id)
                || action.sequence() < 0) return;
        if (w.results.containsKey(action.sequence())) {
            sender.accept(player, Wire.encode(w.results.get(action.sequence())));
            return;
        }
        if (action.sequence() <= w.sequence) return;
        w.sequence = action.sequence();
        budget(w);
        if (++w.events > 60) {
            result(player, w, action, Outcome.RATE_LIMIT);
            return;
        }
        var node = w.document.index().get(action.key());
        boolean navigation =
                node != null
                        && node.control() instanceof UiDocument.VirtualPage
                        && UiSupport.actionValue(node, action.value());
        if (action.revision() < 1
                || action.revision() > w.revision
                || action.revision() < w.actionFloor && !navigation) {
            result(player, w, action, Outcome.STALE);
            return;
        }
        if (!w.ready
                || !navigation
                        && (w.lastReady < w.actionFloor || action.revision() > w.lastReady)) {
            result(player, w, action, Outcome.NOT_READY);
            return;
        }
        if (action.key().equals("@back")) {
            boolean changed = action.value().isEmpty() && action.revision() == w.revision && w.owner.back(player, w);
            result(player, w, action, changed ? Outcome.DISPATCHED : Outcome.INVALID);
            return;
        }
        if (node == null
                || !w.document.enabled(node.key())
                || node.action() == null
                || !UiSupport.actionValue(node, action.value())) {
            result(player, w, action, Outcome.INVALID);
            return;
        }
        if (node.control() instanceof UiDraft draft) {
            if (action.revision() != w.revision) result(player, w, action, Outcome.STALE);
            else receiveDraft(player, w, node, draft, action);
            return;
        }
        if (w.document.surface() == UiDocument.Surface.CHAT_COMPOSER) {
            if (node.kind() == UiDocument.Kind.CHAT_TOOLBAR) {
                if (action.value().equals("OPEN") || action.value().equals("CLOSE")) {
                    boolean opening = action.value().equals("OPEN");
                    if (w.composerOpen == opening) {
                        result(player, w, action, Outcome.DISPATCHED);
                        return;
                    }
                    w.composerOpen = opening;
                }
            } else if (!w.composerOpen) {
                result(player, w, action, Outcome.INVALID);
                return;
            }
        }
        ActionId targetAction = node.action();
        if (node.control() instanceof MeasuredList list) {
            var request = MeasuredList.Request.parse(action.value());
            if (request instanceof MeasuredList.Choose choice) {
                targetAction = list.menuAction(choice).orElseThrow();
            } else {
                long now = clock.getAsLong();
                boolean paging = request instanceof MeasuredList.Page;
                if (now - (paging ? w.lastMeasuredPage : w.lastMeasuredRange) < (paging ? 300 : 180)) {
                    result(player, w, action, Outcome.RATE_LIMIT);
                    return;
                }
                if (paging) w.lastMeasuredPage = now;
                else w.lastMeasuredRange = now;
            }
        }
        var event =
                new Action(
                        player,
                        w.id,
                        node.key(),
                        targetAction,
                        action.value(),
                        action.sequence(),
                        w.revision,
                        w.document.template());
        boolean failed = false;
        for (var listener : List.copyOf(w.owner.listeners))
            try {
                if (w.owner.closed) break;
                listener.accept(event);
            } catch (RuntimeException e) {
                failed = true;
                errors.accept(e);
            }
        result(player, w, action, failed ? Outcome.HANDLER_ERROR : Outcome.DISPATCHED);
    }

    private void result(UUID player, Window window, Wire.UiAction action, Outcome outcome) {
        result(player, window, action, outcome, null);
    }

    private void result(UUID player, Window window, Wire.UiAction action, Outcome outcome, DraftReply draft) {
        var reply =
                new Wire.UiResult(
                        peers.getOrDefault(player, action.epoch()),
                        window.id,
                        window.revision,
                        action.sequence(),
                        outcome, draft);
        window.results.put(action.sequence(), reply);
        while (window.results.size() > 64)
            window.results.remove(window.results.keySet().iterator().next());
        if (supported(player)) sender.accept(player, Wire.encode(reply));
    }

    private void receiveDraft(UUID player, Window window, UiDocument.Node node, UiDraft draft, Wire.UiAction action) {
        String value = action.value();
        if (value.equals("START")) {
            if (!node.key().equals(window.draftKey) || !draft.scope().equals(window.draftScope)) {
                stopDraft(player, window);
                window.draftKey = node.key();
                window.draftScope = draft.scope();
                window.draftExpiry = clock.getAsLong() + DRAFT_ACTIVITY_EXPIRY;
                window.owner.notifyDraftActivity(new DraftActivity(player, window.id, draft.scope(), DraftActivityState.START));
            } else window.draftExpiry = clock.getAsLong() + DRAFT_ACTIVITY_EXPIRY;
            result(player, window, action, Outcome.DISPATCHED);
            return;
        }
        if (value.equals("STOP")) {
            if (node.key().equals(window.draftKey) && draft.scope().equals(window.draftScope)) stopDraft(player, window);
            result(player, window, action, Outcome.DISPATCHED);
            return;
        }
        stopDraft(player, window);
        if (window.pendingDraft != null) {
            result(player, window, action, Outcome.RATE_LIMIT);
            return;
        }
        var listener = window.owner.draftSubmit;
        if (listener == null || !window.owner.current(player, window.id, action.revision())) {
            result(player, window, action, Outcome.STALE);
            return;
        }
        try {
            var event = new DraftSubmit(player, window.id, action.revision(), action.sequence(), node.action(),
                    draft.scope(), value.substring(2), draft.replyTo(), draft.stagedAttachments());
            var reply = Objects.requireNonNull(listener.apply(event)).toCompletableFuture();
            window.pendingDraft = new PendingDraft(action.epoch(), action.revision(), action.sequence(), action.key(),
                    draft.scope(), node.action(), clock.getAsLong() + 10000, reply);
            finishDraft(player, window, clock.getAsLong());
        } catch (RuntimeException error) {
            result(player, window, action, Outcome.HANDLER_ERROR);
            reportDraftError(node.action());
        }
    }

    private void finishDraft(UUID player, Window window, long now) {
        PendingDraft pending = window.pendingDraft;
        if (pending == null) return;
        var editor = window.document.index().get(pending.key());
        boolean stale = !supported(player) || !Objects.equals(peers.get(player), pending.epoch())
                || windows.get(player) != window || !window.document.enabled(pending.key())
                || editor == null || !pending.action().equals(editor.action())
                || !(editor.control() instanceof UiDraft draft) || !pending.scope().equals(draft.scope());
        if (!stale && !pending.reply().isDone() && now < pending.deadline()) return;
        window.pendingDraft = null;
        var receipt = new Wire.UiAction(pending.epoch(), window.id, pending.revision(), pending.sequence(), pending.key(), "");
        if (stale || !pending.reply().isDone()) {
            pending.reply().cancel(false);
            if (windows.get(player) == window) result(player, window, receipt, stale ? Outcome.STALE : Outcome.HANDLER_ERROR);
            return;
        }
        try {
            result(player, window, receipt, Outcome.DISPATCHED, Objects.requireNonNull(pending.reply().join()));
        } catch (RuntimeException error) {
            result(player, window, receipt, Outcome.HANDLER_ERROR);
            reportDraftError(pending.action());
        }
    }

    private void reportDraftError(ActionId action) {
        errors.accept(new IllegalStateException("Local draft submit handler failed for " + action));
    }

    private void stopDraft(UUID player, Window window) {
        String scope = window.draftScope;
        if (scope == null) return;
        window.draftScope = null;
        window.draftKey = null;
        window.owner.notifyDraftActivity(new DraftActivity(player, window.id, scope, DraftActivityState.STOP));
    }

    private void budget(Window w) {
        long now = clock.getAsLong();
        if (now - w.period >= 1000) {
            w.period = now;
            w.events = 0;
            w.bytes = 0;
        }
    }

    private boolean supportsDocument(UiCapabilities cap,UiDocument doc){return outbound.async()?UiAdmissionMemo.supports(cap,doc):cap.supports(doc);}
    private record Transfer(byte[] bytes,UiWire.Snapshot logical,int length,int schema){}
    private Transfer snapshot(UUID player,Window w,UiDocument doc,long revision){
        int schema=schemas.get(player);
        var wireDoc = UiWire.documentAtSchema(doc, schema);
        var logical=new UiWire.Snapshot(w.id,peers.get(player),revision,wireDoc,doc.surface()==UiDocument.Surface.PLAYER_INVENTORY?inventoryContexts.get(player):null,w.back.size());
        if(outbound.async()){int size=UiAdmissionMemo.encodedSize(logical,schema);return new Transfer(null,logical,size,schema);}
        byte[] bytes=UiWire.encode(logical,schema);return new Transfer(bytes,null,bytes.length,schema);
    }

    private void send(UUID player, Window w, Transfer bytes) {
        if(bytes.logical()!=null)outbound.enqueueSnapshot(player,bytes.logical(),bytes.length(),bytes.schema());else outbound.enqueue(player,w.id,()->w.revision,bytes.bytes());
        w.bytes += bytes.length();
    }

    private final class Registration implements Owner {
        private final String namespace;
        private boolean closed;
        private final List<Consumer<Action>> listeners = new ArrayList<>();
        private final List<Consumer<Closed>> closeListeners = new ArrayList<>();
        private final List<Consumer<Ready>> readyListeners = new ArrayList<>();
        private final List<Consumer<DraftActivity>> draftActivityListeners = new ArrayList<>();
        private Function<DraftSubmit, CompletionStage<DraftReply>> draftSubmit;

        Registration(String namespace) {
            this.namespace = namespace;
        }

        public Optional<UiDocument> document(UUID player, UUID session) {
            check();
            var w = window(player, session);
            return !closed && supported(player) && w != null && w.owner == this && w.ready
                    ? Optional.of(w.document)
                    : Optional.empty();
        }

        private void valid(UiDocument doc) {
            check();
            if (closed) throw new IllegalStateException("UI owner closed");
            if (!doc.template().value().startsWith(namespace + ":"))
                throw new IllegalArgumentException("Foreign UI namespace");
            if(outbound.async())UiAdmissionMemo.validate(doc);else UiSupport.validate(doc);
        }

        public boolean current(UUID player, UUID session, long revision) {
            check();
            var w = window(player, session);
            return !closed
                    && supported(player)
                    && w != null
                    && w.owner == this
                    && w.revision == revision
                    && w.ready;
        }

        public UUID open(UUID player, UiDocument document) {
            valid(document);
            if (document.surface() != UiDocument.Surface.WINDOW)
                throw new IllegalArgumentException(
                        "Use hud() or inventory() for persistent surface grants");
            return openSurface(player, document, windows);
        }

        @Override
        public UUID chatComposer(UUID player, UiDocument document) {
            valid(document);
            if (document.surface() != UiDocument.Surface.CHAT_COMPOSER)
                throw new IllegalArgumentException("Expected a chat composer document");
            return openSurface(player, document, composers);
        }

        private UUID openSurface(UUID player, UiDocument document, Map<UUID, Window> surfaces) {
            if (!supported(player))
                throw new IllegalStateException("UI client capability not negotiated");
            if (!supportsDocument(capabilities(player).orElseThrow(),document))
                throw new IllegalStateException("Required UI component set is unavailable");
            if (surfaces.containsKey(player))
                throw new IllegalStateException("Another " + document.surface() + " view is active");
            var w = new Window(this, UUID.randomUUID(), document, clock.getAsLong());
            Transfer data = snapshot(player, w, document, 1);
            if (!outbound.canQueue(player, w.id,data.length()))
                throw new IllegalStateException("UI outbound queue full");
            surfaces.put(player, w);
            send(player, w, data);
            return w.id;
        }

        public boolean inventory(UUID player, UiDocument document) {
            valid(document);
            if (document.surface() != UiDocument.Surface.PLAYER_INVENTORY)
                throw new IllegalArgumentException("Inventory surface required");
            if (!active.test(player)
                    || supported(player) && !supportsDocument(capabilities(player).orElseThrow(),document))
                return false;
            var grants = inventoryGrants.computeIfAbsent(player, k -> new LinkedHashMap<>());
            var previous = grants.get(document.template());
            if (previous != null && previous.owner() != this) return false;
            long count =
                    grants.values().stream()
                                    .filter(
                                            g ->
                                                    !g.document()
                                                            .template()
                                                            .equals(document.template()))
                                    .flatMap(g -> g.document().index().values().stream())
                                    .filter(
                                            n ->
                                                    n.kind() == UiDocument.Kind.ITEM_SLOT
                                                            || n.kind()
                                                                    == UiDocument.Kind
                                                                            .READ_ONLY_SLOT)
                                    .count()
                            + document.index().values().stream()
                                    .filter(
                                            n ->
                                                    n.kind() == UiDocument.Kind.ITEM_SLOT
                                                            || n.kind()
                                                                    == UiDocument.Kind
                                                                            .READ_ONLY_SLOT)
                                    .count();
            if (count > 256
                    || previous == null && grants.size() >= 64
                    || grants.values().stream()
                                            .filter(
                                                    g ->
                                                            !g.document()
                                                                    .template()
                                                                    .equals(document.template()))
                                            .mapToInt(g -> g.document().index().size())
                                            .sum()
                                    + document.index().size()
                            > 2816) return false;
            UiWire.encodedSize(new UiWire.Snapshot(new UUID(0, 0), 0, 1, document, new UUID(0, 0)));
            grants.put(document.template(), new InventoryGrant(this, document));
            if (previous == null || !previous.document().equals(document)) {
                var rejected = inventoryRejected.get(player);
                if (rejected != null) rejected.remove(document.template());
            }
            if (!supported(player)
                    || !inventoryContexts.containsKey(player)
                    || inventoryRejected
                            .getOrDefault(player, Set.of())
                            .contains(document.template())) return true;
            if (!supportsDocument(capabilities(player).orElseThrow(),document)) return false;
            var views = inventories.computeIfAbsent(player, k -> new LinkedHashMap<>());
            var old = views.get(document.template());
            if (old != null) return update(player, old.id, document);
            var w = new Window(this, UUID.randomUUID(), document, clock.getAsLong());
            if (!outbound.canQueue(player, w.id)) return true;
            Transfer data = snapshot(player, w, document, 1);
            if(!outbound.canQueue(player,w.id,data.length()))return true;
            views.put(document.template(), w);
            send(player, w, data);
            return true;
        }

        public void removeInventory(UUID player, ActionId template) {
            check();
            var grants = inventoryGrants.get(player);
            if (grants == null) return;
            var grant = grants.get(template);
            if (grant == null || grant.owner() != this) return;
            grants.remove(template);
            var rejected = inventoryRejected.get(player);
            if (rejected != null) {
                rejected.remove(template);
                if (rejected.isEmpty()) inventoryRejected.remove(player);
            }
            var views = inventories.get(player);
            var w = views == null ? null : views.remove(template);
            if (w != null) {
                outbound.cancel(player, w.id);
                notifyClose(player, w, closed ? CloseReason.OWNER_DISABLED : CloseReason.SERVER);
                if (supported(player))
                    sender.accept(player, Wire.encode(new Wire.UiClose(peers.get(player), w.id)));
            }
            if (grants.isEmpty()) inventoryGrants.remove(player);
        }

        public boolean hud(UUID player, UiDocument document) {
            valid(document);
            if (document.surface() != UiDocument.Surface.HUD)
                throw new IllegalArgumentException("HUD surface required");
            if (!supported(player) || !supportsDocument(capabilities(player).orElseThrow(),document))
                return false;
            var groups = huds.computeIfAbsent(player, k -> new HashMap<>());
            var old = groups.get(document.template());
            if (old != null && old.owner != this) return false;
            if (groups.values().stream()
                                    .filter(w -> w != old)
                                    .mapToInt(w -> w.document.index().size())
                                    .sum()
                            + document.index().size()
                    > 256) return false;
            if (old == null && groups.size() >= 64) return false;
            if (old != null && old.document.equals(document)) return true;
            var w =
                    old == null
                            ? new Window(this, UUID.randomUUID(), document, clock.getAsLong())
                            : old;
            budget(w);
            Transfer data = snapshot(player, w, document, old == null ? 1 : w.revision + 1);
            if (w.bytes + data.length() > 512 * 1024 || !outbound.canQueue(player, w.id,data.length()))
                return false;
            if (old != null) w.revision++;
            w.document = document;
            groups.put(document.template(), w);
            send(player, w, data);
            return true;
        }

        public void removeHud(UUID player, ActionId template) {
            check();
            var groups = huds.get(player);
            if (groups == null) return;
            var w = groups.get(template);
            if (w != null && w.owner == this) {
                groups.remove(template);
                outbound.cancel(player, w.id);
                notifyClose(player, w, closed ? CloseReason.OWNER_DISABLED : CloseReason.SERVER);
                if (supported(player))
                    sender.accept(player, Wire.encode(new Wire.UiClose(peers.get(player), w.id)));
            }
            if (groups.isEmpty()) huds.remove(player);
        }

        public boolean update(UUID player, UUID session, UiDocument document) {
            return update(player, session, document, false, Set.of());
        }

        @Override
        public boolean updateLive(UUID player, UUID session, UiDocument document) {
            return updateLive(player, session, document, Set.of());
        }

        @Override
        public boolean updateLive(UUID player, UUID session, UiDocument document, Set<String> liveLabelKeys) {
            return update(player, session, document, true, Objects.requireNonNull(liveLabelKeys));
        }

        @Override public boolean navigate(UUID player, UUID session, long revision, UiDocument child,
                                          Supplier<Optional<UiDocument>> parent) {
            valid(child);
            Objects.requireNonNull(parent);
            if (!current(player, session, revision)) return false;
            var w = windows.get(player);
            if (w == null || !w.id.equals(session) || schemas.get(player) < 33 || w.back.size() >= 4
                    || child.surface() != UiDocument.Surface.WINDOW || child.template().equals(w.document.template())
                    || child.root().kind() == UiDocument.Kind.RADIAL
                    || !supportsDocument(capabilities(player).orElseThrow(), child)) return false;
            w.back.addLast(new ReturnWindow(w.document.template(), parent));
            if (replaceWindow(player, w, child)) return true;
            w.back.removeLast();
            return false;
        }

        private boolean back(UUID player, Window w) {
            if (w.back.isEmpty()) return false;
            var route = w.back.peekLast();
            long revision = w.revision;
            UiDocument previous;
            try { previous = route.provider().get().orElse(null); }
            catch (RuntimeException error) { errors.accept(error); return false; }
            if (!current(player, w.id, revision)) return false;
            if (previous == null || !previous.template().equals(route.template()) || previous.surface() != UiDocument.Surface.WINDOW
                    || previous.root().kind() == UiDocument.Kind.RADIAL) return false;
            try { valid(previous); }
            catch (IllegalArgumentException invalid) { errors.accept(invalid); return false; }
            if (!supportsDocument(capabilities(player).orElseThrow(), previous)) return false;
            w.back.removeLast();
            if (replaceWindow(player, w, previous)) return true;
            w.back.addLast(route);
            return false;
        }

        private boolean replaceWindow(UUID player, Window w, UiDocument next) {
            var data = snapshot(player, w, next, w.revision + 1);
            budget(w);
            if (w.bytes + data.length() > 512 * 1024 || !outbound.canQueue(player, w.id, data.length())) return false;
            w.document = next;
            w.actionFloor = ++w.revision;
            send(player, w, data);
            stopDraft(player, w);
            if (w.pendingDraft != null) {
                w.pendingDraft.reply().cancel(false);
                w.pendingDraft = null;
            }
            return true;
        }

        private boolean update(UUID player, UUID session, UiDocument document, boolean live, Set<String> liveLabelKeys) {
            valid(document);
            var w = window(player, session);
            if (!supported(player)
                    || w == null
                    || w.owner != this
                    || !w.id.equals(session)
                    || !supportsDocument(capabilities(player).orElseThrow(),document)) return false;
            if (document.surface() != w.document.surface())
                throw new IllegalArgumentException("UI surface changed within session");
            if (!document.template().equals(w.document.template()))
                throw new IllegalArgumentException("Window template changed");
            if (document.equals(w.document)) return true;
            Transfer data = snapshot(player, w, document, w.revision + 1);
            budget(w);
            if (w.bytes + data.length() > 512 * 1024 || !outbound.canQueue(player, w.id,data.length()))
                return false;
            if (!live || !UiInteractionGuard.same(w.document, document, liveLabelKeys))
                w.actionFloor = w.revision + 1;
            w.document = document;
            w.revision++;
            if (document.surface() == UiDocument.Surface.PLAYER_INVENTORY)
                inventoryGrants
                        .get(player)
                        .put(document.template(), new InventoryGrant(this, document));
            send(player, w, data);
            if (w.draftKey != null) {
                var editor = document.index().get(w.draftKey);
                if (editor == null || !document.enabled(w.draftKey)
                        || !(editor.control() instanceof UiDraft draft) || !draft.scope().equals(w.draftScope))
                    stopDraft(player, w);
            }
            finishDraft(player, w, clock.getAsLong());
            return true;
        }

        public void close(UUID player, UUID session) {
            check();
            var w = window(player, session);
            if (w != null && w.owner == this && w.id.equals(session)) {
                if (w.document.surface() == UiDocument.Surface.PLAYER_INVENTORY) {
                    removeInventory(player, w.document.template());
                    return;
                }
                if (w.document.surface() == UiDocument.Surface.CHAT_COMPOSER) composers.remove(player, w);
                else windows.remove(player, w);
                outbound.cancel(player, w.id);
                notifyClose(player, w, closed ? CloseReason.OWNER_DISABLED : CloseReason.SERVER);
                if (supported(player))
                    sender.accept(player, Wire.encode(new Wire.UiClose(peers.get(player), w.id)));
            }
        }

        public Subscription onAction(Consumer<Action> listener) {
            check();
            if (closed) throw new IllegalStateException("UI owner closed");
            listeners.add(Objects.requireNonNull(listener));
            return () -> {
                check();
                listeners.remove(listener);
            };
        }

        @Override
        public Subscription onDraftSubmit(Function<DraftSubmit, DraftReply> listener) {
            Objects.requireNonNull(listener);
            return onDraftSubmitAsync(event -> CompletableFuture.completedFuture(listener.apply(event)));
        }

        @Override
        public Subscription onDraftSubmitAsync(Function<DraftSubmit, CompletionStage<DraftReply>> listener) {
            check();
            if (closed || draftSubmit != null) throw new IllegalStateException("Draft submit handler already registered or owner closed");
            draftSubmit = Objects.requireNonNull(listener);
            return () -> {
                check();
                if (draftSubmit == listener) draftSubmit = null;
            };
        }

        @Override
        public Subscription onDraftActivity(Consumer<DraftActivity> listener) {
            check();
            if (closed) throw new IllegalStateException("UI owner closed");
            draftActivityListeners.add(Objects.requireNonNull(listener));
            return () -> {
                check();
                draftActivityListeners.remove(listener);
            };
        }

        private void notifyDraftActivity(DraftActivity event) {
            for (var listener : List.copyOf(draftActivityListeners)) {
                try { listener.accept(event); }
                catch (RuntimeException error) { errors.accept(error); }
            }
        }

        private void notifyReady(UUID player, Window w) {
            for (var listener : List.copyOf(readyListeners))
                try {
                    listener.accept(new Ready(player, w.id, w.revision, w.document.template()));
                } catch (RuntimeException e) {
                    errors.accept(e);
                }
        }

        public Subscription onReady(Consumer<Ready> listener) {
            check();
            if (closed) throw new IllegalStateException("UI owner closed");
            readyListeners.add(Objects.requireNonNull(listener));
            return () -> {
                check();
                readyListeners.remove(listener);
            };
        }

        private void notifyClose(UUID player, Window w, CloseReason reason) {
            stopDraft(player, w);
            if (w.pendingDraft != null) {
                w.pendingDraft.reply().cancel(false);
                w.pendingDraft = null;
            }
            var event = new Closed(player, w.id, reason, w.document.template());
            for (var listener : List.copyOf(closeListeners))
                try {
                    listener.accept(event);
                } catch (RuntimeException e) {
                    errors.accept(e);
                }
        }

        public Subscription onClose(Consumer<Closed> listener) {
            check();
            if (closed) throw new IllegalStateException("UI owner closed");
            closeListeners.add(Objects.requireNonNull(listener));
            return () -> {
                check();
                closeListeners.remove(listener);
            };
        }

        public void close() {
            check();
            if (closed) return;
            closed = true;
            for (var viewer : List.copyOf(inventoryGrants.entrySet()))
                for (var template : List.copyOf(viewer.getValue().keySet()))
                    removeInventory(viewer.getKey(), template);
            for (var viewer : List.copyOf(huds.entrySet()))
                for (var template : List.copyOf(viewer.getValue().keySet()))
                    removeHud(viewer.getKey(), template);
            for (var entry : List.copyOf(windows.entrySet()))
                if (entry.getValue().owner == this) close(entry.getKey(), entry.getValue().id);
            for (var entry : List.copyOf(composers.entrySet()))
                if (entry.getValue().owner == this) close(entry.getKey(), entry.getValue().id);
            listeners.clear();
            closeListeners.clear();
            readyListeners.clear();
            draftActivityListeners.clear();
            draftSubmit = null;
            owners.remove(namespace, this);
        }
    }
}

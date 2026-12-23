package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.function.*;

/** Confined to the owning platform thread. Transport UUID comes from authenticated connection, never a packet. */
public final class BridgeServer implements ExpertBridgeApi {
    private MultimediaRouter multimedia;
    private BiConsumer<UUID, MultimediaControl.Preference> mediaPreference;
    private Consumer<UUID> mediaRetire;

    public void configureMultimedia(MultimediaRouter router, BiConsumer<UUID, MultimediaControl.Preference> preference, Consumer<UUID> retire) {
        thread();
        if (multimedia != null || !sessions.isEmpty()) throw new IllegalStateException("Configure multimedia before connections");
        multimedia = Objects.requireNonNull(router);
        mediaPreference = Objects.requireNonNull(preference);
        mediaRetire = Objects.requireNonNull(retire);
    }

    @Override public boolean hasMultimedia() { return multimedia != null; }
    @Override public Multimedia multimedia() {
        if (multimedia == null) throw new UnsupportedOperationException("Multimedia unavailable");
        return multimedia;
    }

    public boolean sendMultimedia(UUID player, MultimediaControl.Message message, Runnable failed) {
        thread();
        var session = sessions.get(player);
        if (multimedia == null || session == null || session.state != ClientState.ACTIVE
                || session.epoch != message.epoch() || !ModVersion.supportsMultimedia(session.version)) return false;
        byte[] payload = MultimediaControl.encode(message);
        if (completionDispatch != null)
            return completionDispatch.submitCritical(player, payload, ignored -> {}, reason -> failed.run());
        try {
            return trySendProtectedVisual(player, payload);
        } catch (IllegalStateException failure) {
            failed.run();
            return false;
        }
    }

    public enum OutboundRuntimeMode { LEGACY, ASYNC_PREPARATION_ONLY, ASYNC_PREPARATION_AND_PROTECTED_DISPATCH }
    /** Owner-only snapshot of configured implementation, not configuration text or throughput readiness. */
    public OutboundRuntimeMode outboundRuntimeMode(){
        thread();
        if(protectedOutbox!=null)return OutboundRuntimeMode.ASYNC_PREPARATION_AND_PROTECTED_DISPATCH;
        return outboundWorkers!=null?OutboundRuntimeMode.ASYNC_PREPARATION_ONLY:OutboundRuntimeMode.LEGACY;
    }
    private OrderedVisualOutbox protectedOutbox;
    private int protectedDispatchFrames = 64;
    private long protectedDispatchBytes, protectedDispatchNanos;
    /** Owner-only experimental budget. Configure before sessions; defaults remain frame-only 64.
     * At most the bounded 256 retained jobs; bytes permit every legal Wire frame and are capped
     * by the existing 64 MiB outbox retention bound. Nanos is cooperative, not preemptive. */
    public void configureProtectedDispatchBudget(int frames, long bytes, long nanos) {
        thread();
        if (!sessions.isEmpty()) throw new IllegalStateException("Configure before connections");
        if (frames < 1 || frames > 256 || bytes < Wire.MAX_BYTES || bytes > 64L*1024*1024
                || nanos < 1 || nanos > 1_000_000_000L) throw new IllegalArgumentException("Protected dispatch budget");
        protectedDispatchFrames=frames;protectedDispatchBytes=bytes;protectedDispatchNanos=nanos;
    }
    private void pumpConfiguredProtectedOutbox() {
        if(protectedDispatchNanos==0)protectedOutbox.pump(64);
        else protectedOutbox.pump(protectedDispatchFrames,protectedDispatchBytes,protectedDispatchNanos);
    }

    private ProtectedDispatch completionDispatch;
    /** Explicit opt-in using the same bounded runtime preparation pool. */
    public void configureProtectedOutbox(){thread();if(outboundWorkers==null)throw new IllegalStateException("Async preparation pool required");configureProtectedOutbox(outboundWorkers);}
    /** HELD boundary: aggregate gates required before enabling by default. */
    public void configureProtectedOutbox(java.util.concurrent.Executor workers) {
        thread(); if(outboundPreparation==null)throw new IllegalStateException("Async preparation pool required");
        if(protectedOutbox!=null||!sessions.isEmpty())throw new IllegalStateException("Configure before connections");
        protectedOutbox=new OrderedVisualOutbox(workers,new OrderedVisualOutbox.Port(){
            public boolean current(OrderedVisualOutbox.Key key){var s=sessions.get(key.player());return s!=null&&s.state==ClientState.ACTIVE&&s.epoch==key.epoch()&&s.visualCrypto==key.crypto();}
            public void send(OrderedVisualOutbox.Key key,byte[] wire){thread();if(!current(key))throw new IllegalStateException("Stale crypto send");transport.send(key.player(),wire);}
            public void retire(OrderedVisualOutbox.Key key,String reason){thread();if(current(key))recoverProtectedSession(key.player(),sessions.get(key.player()),key.epoch(),key.crypto());}
        },clock,256,32,64L*1024*1024,8,10000,64,4);
        ProtectedDispatch dispatch=new ProtectedDispatch(){
            public boolean submit(UUID player,byte[] payload,java.util.function.LongConsumer success,java.util.function.Consumer<String> failure){return submitCompletion(player,payload,success,failure,false);}
            public boolean submitCritical(UUID player,byte[] payload,java.util.function.LongConsumer success,java.util.function.Consumer<String> failure){return submitCompletion(player,payload,success,failure,true);}
            public boolean submitVisualBatch(UUID player,VisualBatchPayload batch,java.util.function.LongConsumer success,java.util.function.Consumer<String> failure,boolean critical){
                thread();var s=sessions.get(player);if(protectedOutbox==null||s==null||s.visualCrypto==null||s.state!=ClientState.ACTIVE||visualService.version(player)<13)return false;
                return protectedOutbox.offerVisualBatch(new OrderedVisualOutbox.Key(player,s.epoch,s.visualCrypto),batch,new OrderedVisualOutbox.Completion(){public void dispatched(long at){success.accept(at);}public void failed(String why){failure.accept(why);}},critical);
            }
        public Retirement captureRetirement(UUID player,long epoch){
            thread();var captured=sessions.get(player);
            if(captured==null||captured.epoch!=epoch||captured.state!=ClientState.ACTIVE||captured.visualCrypto==null)throw new IllegalStateException("No matching protected session");
            var crypto=captured.visualCrypto;
            return reason->{thread();var current=sessions.get(player);if(current==captured&&current.epoch==epoch&&current.visualCrypto==crypto)recoverProtectedSession(player,captured,epoch,crypto);};
        }
        };
        completionDispatch=dispatch;
        visualService.protectedDispatch(dispatch);uiService.protectedDispatch(dispatch);worldService.configureProtectedDispatch(dispatch);
        if(animationService!=null)animationService.configureProtectedDispatch(dispatch);
        // Explicit opt-in only; aggregate performance/recovery gates precede runtime activation.

    }
    /** Exact failed crypto epoch only. Uses ordinary Probe/Hello/consent handshake, never reuses sealed sequence. */
    private void recoverProtectedSession(UUID player,Session expected,long epoch,VisualSessionCrypto crypto){
        thread();if(expected==null||sessions.get(player)!=expected||expected.epoch!=epoch||expected.visualCrypto!=crypto)return;
        switchBackend(player,expected.backend);
    }
    /** Admission only. Every caller must defer payload/timer/revision commit until completion.dispatched. */
    private boolean submitCompletion(UUID player,byte[] payload,java.util.function.LongConsumer success,java.util.function.Consumer<String> failure,boolean critical){
        thread();var s=sessions.get(player);if(protectedOutbox==null||s==null||s.visualCrypto==null||s.state!=ClientState.ACTIVE||visualService.version(player)<13)return false;
        return protectedOutbox.offer(new OrderedVisualOutbox.Key(player,s.epoch,s.visualCrypto),payload,new OrderedVisualOutbox.Completion(){public void dispatched(long at){success.accept(at);}public void failed(String why){failure.accept(why);}},critical);
    }
    public boolean submitProtectedVisual(UUID player,byte[] payload,OrderedVisualOutbox.Completion completion){
        thread();if(protectedOutbox==null)throw new IllegalStateException("Async crypto not configured");
        var s=sessions.get(player);if(s==null||s.visualCrypto==null||s.state!=ClientState.ACTIVE||visualService.version(player)<13)return false;
        return protectedOutbox.offer(new OrderedVisualOutbox.Key(player,s.epoch,s.visualCrypto),payload,completion);
    }
    public void pumpProtectedOutbox(int budget){thread();if(protectedOutbox!=null)protectedOutbox.pump(budget);}

    /** Prepare block deltas produced after this tick's regular transport pass. */
    public void preparePendingBlockFrames() {
        thread();
        if (protectedOutbox != null && worldService.prepareBlockDeltas()) protectedOutbox.startPending();
    }

    public void closeProtectedOutbox(){thread();if(protectedOutbox!=null)protectedOutbox.close();}


    @Override
    public boolean hasContextInput() {
        return true;
    }

    private ItemStores itemService;

    @Override
    public boolean hasItemStores() {
        thread();
        return itemService != null;
    }

    @Override
    public ItemStores itemStores() {
        thread();
        if (itemService == null)
            throw new UnsupportedOperationException("Item storage adapter unavailable");
        return itemService;
    }

    public void installItemStores(ItemStores service) {
        thread();
        if (itemService != null) throw new IllegalStateException("Item storage already installed");
        itemService = Objects.requireNonNull(service);
    }

    private ServerUis uiService;
    private boolean backendUiRelay;

    /** Proxy deployment owns UI on the current backend, not concurrently in proxy plugins. Configure before publication. */
    public void backendUiRelay() {
        thread();
        if (!sessions.isEmpty())
            throw new IllegalStateException("Configure UI routing before connections");
        backendUiRelay = true;
    }

    @Override
    public boolean hasUis() {
        thread();
        return !backendUiRelay;
    }

    @Override
    public Uis uis() {
        thread();
        if (backendUiRelay)
            throw new UnsupportedOperationException("Register UI owners on the current backend");
        return uiService;
    }

    private ServerAnimations animationService;

    public void installAnimations(ServerAnimations service) {
        thread();
        if (animationService != null || !sessions.isEmpty())
            throw new IllegalStateException("Install animations before connections");
        animationService = Objects.requireNonNull(service);
        animationService.avatarAdmission(avatarService::admitsRig);
    if(completionDispatch!=null)animationService.configureProtectedDispatch(completionDispatch);
    }

    @Override
    public boolean hasAnimations() {
        thread();
        return animationService != null;
    }

    @Override
    public Animations animations() {
        thread();
        if (animationService == null)
            throw new UnsupportedOperationException("Animation service unavailable");
        return animationService;
    }

    private BiConsumer<UUID, Wire.ResourceReady> resourceReadyListener = (player, ready) -> {};
    public void onResourceReady(BiConsumer<UUID, Wire.ResourceReady> listener) {
        thread(); resourceReadyListener = Objects.requireNonNull(listener);
    }

    private BiConsumer<UUID, List<String>> visualCacheListener = (player, hashes) -> {};
    public void onVisualCache(BiConsumer<UUID, List<String>> listener) {
        thread(); visualCacheListener = Objects.requireNonNull(listener);
    }

    private ServerVisuals visualService;
    private Consumer<UUID> initialEnrollmentOpened = ignored -> {};

    public void initialEnrollmentOpened(Consumer<UUID> listener) {
        thread();
        initialEnrollmentOpened = Objects.requireNonNull(listener);
    }
    private ServerWorldVisuals worldService;
    private ServerPhysics physicsService;
    private final ServerResourceProfiles profileService;
    private ServerCameras cameraService;
    private ServerActorControl actorControlService;
    private ServerActorCollisions collisionService;
    private ServerSceneButtons sceneButtonService;
    private ServerActionPicks actionPickService;
    @Override public boolean hasActionPicks(){thread();return !backendUiRelay;}
    @Override public ActionPicks actionPicks(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Action picks require backend ownership");return actionPickService;}
    @Override public boolean hasSceneButtons(){thread();return !backendUiRelay;}
    @Override public SceneButtons sceneButtons(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Buttons require backend ownership");return sceneButtonService;}
    @Override public boolean hasActorCollisions(){thread();return !backendUiRelay;}
    @Override public ActorCollisions actorCollisions(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Collision requires backend ownership");return collisionService;}
    @Override public boolean hasActorControl(){thread();return !backendUiRelay;}
    @Override public ActorControl actorControl(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Actor control requires backend ownership");return actorControlService;}
    private ServerAvatars avatarService;
    private ServerClientNotices clientNoticeService;
    @Override public boolean hasClientNotices() { thread(); return !backendUiRelay; }
    @Override public ClientNotices clientNotices() { thread(); if (backendUiRelay) throw new UnsupportedOperationException("Client notices require backend ownership"); return clientNoticeService; }
    private ServerSceneMedia sceneMediaService;
    @Override public boolean hasSceneMedia(){thread();return !backendUiRelay;}
    @Override public SceneMedia sceneMedia(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Media requires backend ownership");return sceneMediaService;}

    private final ServerCinematics cinematicService;
    private boolean cinematicDimensionsConfigured;

    @Override public boolean hasCinematics() { thread(); return !backendUiRelay && cinematicDimensionsConfigured; }
    @Override public Cinematics cinematics() {
        if (!hasCinematics()) throw new UnsupportedOperationException("Cinematics require a local world adapter");
        return cinematicService;
    }

    public void cinematicDimensions(java.util.function.Function<UUID, String> dimension) {
        thread();
        cinematicService.dimensions(dimension);
        cinematicDimensionsConfigured = true;
    }

    public void releaseCinematics(String owner) {
        thread();
        cinematicService.release(owner);
    }
    private ServerAvatarConstraints avatarConstraintService;
    @Override public boolean hasAvatarConstraints(){thread();return !backendUiRelay;}
    @Override public AvatarConstraints avatarConstraints(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Peer constraints require backend ownership");return avatarConstraintService;}
    private ServerAvatarContacts avatarContactService;
    private ServerAvatarFreeTouches freeTouchService;
    @Override public boolean hasAvatarContacts() { thread(); return !backendUiRelay; }
    @Override public boolean hasAvatarFreeTouches(){return !backendUiRelay;}
    @Override public AvatarFreeTouches avatarFreeTouches(){thread();if(backendUiRelay)throw new UnsupportedOperationException("Free touch backend ownership required");return freeTouchService;}
    @Override public AvatarContacts avatarContacts() { thread(); if(backendUiRelay)throw new UnsupportedOperationException("Contacts require backend ownership"); return avatarContactService; }
    @Override public boolean hasAvatars() { thread(); return !backendUiRelay; }
    @Override public Avatars avatars() { thread(); if(backendUiRelay)throw new UnsupportedOperationException("Avatars require backend ownership"); return avatarService; }
    @Override public boolean hasCameras() { thread(); return true; }
    @Override public Cameras cameras() { thread(); return cameraService; }
    @Override public boolean hasWorldVisuals() { thread(); return true; }
    @Override public WorldVisuals worldVisuals() { thread(); return worldService; }
    @Override public boolean hasPhysics() { thread(); return physicsService != null; }
    @Override public boolean hasResourceProfiles() { thread(); return !backendUiRelay; }
    @Override public ResourceProfiles resourceProfiles() {
        thread();
        if (backendUiRelay) throw new UnsupportedOperationException("Resource profiles require backend ownership");
        return profileService;
    }
    public List<ResourceProfiles.CatalogStatus> resourceCatalogDiagnostics(UUID viewer) {
        thread();
        return backendUiRelay ? List.of() : profileService.catalogDiagnostics(viewer);
    }
    @Override public Physics physics() {
        thread();
        if (physicsService == null) throw new UnsupportedOperationException("Physics unavailable on this adapter");
        return physicsService;
    }

    public void installPhysics() {
        thread();
        if (physicsService != null || !sessions.isEmpty()) throw new IllegalStateException("Install physics before connections");
        physicsService = new ServerPhysics(this::sendPhysics, clock);
        visualService.bundleBulkGate(physicsService::allowBulk);
    }


    @Override
    public Visuals visuals() {
        thread();
        return visualService;
    }

    public interface Transport {
        void send(UUID player, byte[] data);

        void warn(UUID player, ClientState state);
    }

    private static final int MAX_BATCHED_VISUAL_ACKS_PER_SECOND = 384;

    private static final class Session {
        long epoch, sequence = -1, joined, rateWindow, lastProbe;
        int frames, batchedVisualAcks;
        boolean consent, warned, contexts, wheel;
        VisualSessionCrypto visualCrypto;
        String backend, version;
        ClientState state = ClientState.UNKNOWN;
        final ArrayDeque<Long> inputTimes = new ArrayDeque<>();
        final Map<ActionId, Long> holds = new HashMap<>();
        final Set<UUID> nativePackOffers = new LinkedHashSet<>();
        boolean nativePackBatches, visualReadyBatches;
        final BridgeManifest manifest = new BridgeManifest();
    }

    private final BridgeActionCatalog actions;
    private final BridgeInput backendInput = new BackendInput();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final List<Consumer<InputEvent>> inputs = new ArrayList<>();
    private final List<Consumer<SessionEvent>> changes = new ArrayList<>();
    private final String network, backend, minimum;
    private final Transport transport;
    private final LongSupplier clock;
    private final Thread owner = Thread.currentThread();
    private final int rateLimit;
    private boolean warningOnce = true;
    private final long timeout;
    private long epochCounter = new java.security.SecureRandom().nextLong() & Long.MAX_VALUE;
    private final Consumer<RuntimeException> errors;
    private final java.util.concurrent.ThreadPoolExecutor outboundWorkers;
    private final OutboundPreparation outboundPreparation;

    private final class BackendInput implements BridgeInput {
        @Override
        public void register(ActionDefinition action) {
            BridgeServer.this.register(BridgeActionCatalog.Owner.BACKEND, action);
        }

        @Override
        public void update(ActionDefinition action) {
            BridgeServer.this.update(BridgeActionCatalog.Owner.BACKEND, action);
        }

        @Override
        public void unregister(ActionId id) {
            BridgeServer.this.unregister(BridgeActionCatalog.Owner.BACKEND, id);
        }

        @Override
        public void availability(UUID player, ActionId id, boolean available) {
            BridgeServer.this.availability(
                    BridgeActionCatalog.Owner.BACKEND, player, id, available);
        }

        @Override
        public Subscription onInput(Consumer<InputEvent> listener) {
            return BridgeServer.this.onInput(listener);
        }

        @Override
        public boolean hasContextInput() {
            return BridgeServer.this.hasContextInput();
        }

        @Override
        public void registerContext(InputContext context) {
            BridgeServer.this.registerContext(context);
        }

        @Override
        public void unregisterContext(ActionId id) {
            BridgeServer.this.unregisterContext(id);
        }

        @Override
        public boolean supportsContexts(UUID player) {
            return BridgeServer.this.supportsContexts(player);
        }

        @Override
        public boolean supportsWheelInput(UUID player) {
            return BridgeServer.this.supportsWheelInput(player);
        }
    }

    public BridgeServer(
            String network,
            String backend,
            String minimum,
            int maxActions,
            int rateLimit,
            long timeout,
            Transport transport,
            LongSupplier clock,
            Consumer<RuntimeException> errors) {this(network,backend,minimum,maxActions,rateLimit,timeout,transport,clock,errors,false);}
    public BridgeServer(String network,String backend,String minimum,int maxActions,int rateLimit,long timeout,Transport transport,LongSupplier clock,Consumer<RuntimeException> errors,boolean asyncOutbound) {
        if (network.isBlank()
                || backend.isBlank()
                || network.length() > 128
                || backend.length() > 128
                || maxActions < 1
                || maxActions > 128
                || rateLimit < 1
                || rateLimit > 1000
                || timeout < 100
                || timeout > 60000)
            throw new IllegalArgumentException("Invalid bridge configuration");
        Wire.identity(network);
        Wire.identity(backend);
        this.network = network;
        this.backend = backend;
        this.minimum = minimum;
        this.actions = new BridgeActionCatalog(maxActions);
        this.rateLimit = rateLimit;
        this.timeout = timeout;
        this.transport = transport;
        this.clock = clock;
        this.errors = errors;
        outboundWorkers=asyncOutbound?new OutboundWorkerScheduler(128,3,java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(250),r->{Thread t=new Thread(r,"ExpertBridge-outbound-prepare");t.setDaemon(true);t.setContextClassLoader(BridgeServer.class.getClassLoader());return t;},8):null;
        outboundPreparation=asyncOutbound?new OutboundPreparation(outboundWorkers,128,4,64L*1024*1024,true):null;
        this.uiService =
                new ServerUis(
                        id -> state(id) == ClientState.ACTIVE, this::sendUiPayload, clock, errors,outboundPreparation);
        this.visualService =
                new ServerVisuals(id -> state(id) == ClientState.ACTIVE, this::sendProtectedVisualRequired, clock,outboundPreparation==null?null:new ResourceChunkPreparation(outboundPreparation));
        visualService.resourcePlan((viewer, plan) -> transport.send(viewer, Wire.encode(plan)));
        visualService.vanillaPackPlan((viewer, plan) -> {
            var session = sessions.get(viewer);
            if (session == null || session.state != ClientState.ACTIVE || session.visualCrypto == null
                    || !ModVersion.supportsCatalog(session.version)) return false;
            transport.send(viewer, Wire.encode(plan));
            if (sessions.get(viewer) == session) rememberNativePackOffer(viewer, plan.id());
            return true;
        });
        visualService.vanillaPackBatchEnd(this::finishNativePackBatch);
        this.avatarService = new ServerAvatars(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, new ServerAvatars.SourceAuthority(){
            public boolean owns(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference reference){return animationService != null && animationService.ownsTimeline(viewer,owner,actor,reference);}
            public boolean ownsStream(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference reference){return animationService != null && animationService.ownsStream(viewer,owner,actor,reference);}
            public boolean ownsAvatarStream(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference reference){return animationService != null && animationService.ownsAvatarStream(viewer,owner,actor,reference);}
        });
        this.actorControlService = new ServerActorControl(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, (viewer,owner,reference) -> animationService != null && animationService.ownsControl(viewer,owner,reference),(viewer,owner,scene)->avatarConstraintService!=null&&avatarConstraintService.ownsFollower(viewer,owner,scene));
        this.clientNoticeService = new ServerClientNotices(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock);
        this.sceneMediaService = new ServerSceneMedia(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, errors, (viewer,owner,actor,reference) -> animationService != null && animationService.ownsTimeline(viewer,owner,actor,reference), visualService);
        this.cinematicService = new ServerCinematics(id -> hasCinematics() && state(id) == ClientState.ACTIVE,
                transport::send, () -> worldService.serverTickMillis() / 50, errors);
        this.avatarConstraintService = new ServerAvatarConstraints(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, errors, avatarService::ownedReady, (viewer,owner,leader,follower,sources) -> animationService != null && animationService.ownsRelativePair(viewer,owner,leader,follower,sources));
        this.actionPickService = new ServerActionPicks(id->!backendUiRelay&&state(id)==ClientState.ACTIVE,id->actions.definition(id)!=null&&actions.definition(id).events().contains(EventType.PRESS),transport::send);
        this.sceneButtonService = new ServerSceneButtons(id -> !backendUiRelay && state(id)==ClientState.ACTIVE,transport::send,clock,(viewer,owner,a)->avatarService.ownedReady(viewer,a.token(),a.actor(),owner,a.hash(),a.revision()));
        this.collisionService = new ServerActorCollisions(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, (viewer,owner,a) -> avatarService.ownedReady(viewer,a.token(),a.actor(),owner,a.hash(),a.revision()));
        this.avatarContactService = new ServerAvatarContacts(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, errors, avatarService::ownedReady);
        this.freeTouchService = new ServerAvatarFreeTouches(id -> !backendUiRelay && state(id) == ClientState.ACTIVE, transport::send, clock, errors, avatarService::ownedReady,new ServerAvatarFreeTouches.RetainedAvatars(){
            public boolean valid(FreeTouchReleasedLedger.Identity id){return avatarService.retainedTouchReady(id.viewer(),id.epoch(),id.owner(),id.target());}
            public boolean accepts(FreeTouchReleasedLedger.Identity id,MutableHumanoidAppearance value){return avatarService.retainedTouchAppearance(id.viewer(),id.epoch(),id.owner(),id.target(),value);}
            public boolean renew(FreeTouchReleasedLedger.Identity id,int lease){return valid(id)&&avatarService.renew(id.viewer(),id.target().token(),lease);}
            public void unbind(FreeTouchReleasedLedger.Identity id){avatarService.unbindRetained(id.viewer(),id.target().token());}
        });
        this.cameraService = new ServerCameras(id -> state(id) == ClientState.ACTIVE, transport::send, clock, errors);
        this.worldService = new ServerWorldVisuals(id -> state(id) == ClientState.ACTIVE, this::sendProtectedVisual, clock);
        this.profileService = new ServerResourceProfiles(viewer -> {
            var session = sessions.get(viewer);
            return session == null ? null : new ServerResourceProfiles.Session(session.epoch, session.backend,
                    session.state == ClientState.ACTIVE);
        }, visualService, worldService, () -> physicsService, clock, errors);
        profileService.nativePackOffers(this::rememberNativePackOffer);
    }

    @Override
    public Optional<String> clientVersion(UUID player) {
        thread();
        var s = sessions.get(player);
        return s == null ? Optional.empty() : Optional.ofNullable(s.version);
    }

    private void thread() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException(
                    "ExpertBridge API must run on the owning server thread");
    }

    /** Platform adapter view whose actions cannot mutate proxy-owned registrations. */
    public BridgeInput backendInput() {
        thread();
        return backendInput;
    }

    public void connect(UUID player) {
        connect(player, backend);
    }

    public void connect(UUID player, String backendId) {
        thread(); Wire.identity(backendId);
        var failures = new ExactRetirements.Failures();
        failures.run(() -> disconnect(player));
        var session = new Session();
        session.backend = backendId; session.epoch = ++epochCounter;
        session.joined = session.rateWindow = clock.getAsLong();
        sessions.put(player, session);
        failures.run(() -> changed(player, session));
        failures.throwIfAny();
    }

    /** Every service is attempted. Only a real teardown/new epoch may forget pending identities. */
    private void teardownServices(UUID player, long epoch, Uis.CloseReason reason, boolean epochReset,
            ExactRetirements.Failures failures) {
        if (mediaRetire != null) failures.run(() -> mediaRetire.accept(player));
        if (reason == null) failures.run(() -> uiService.disconnect(player));
        else failures.run(() -> uiService.disable(player, reason));
        failures.run(() -> visualService.disconnect(player));
        failures.run(() -> worldService.disconnect(player));
        if (physicsService != null) failures.run(() -> physicsService.disconnect(player));
        failures.run(() -> { if (epochReset) cameraService.disconnect(player); else cameraService.negotiate(player, epoch, 0); });
        failures.run(() -> actorControlService.disconnect(player));
        failures.run(() -> collisionService.disconnect(player));
        failures.run(() -> sceneButtonService.disconnect(player));
        failures.run(() -> actionPickService.disconnect(player));
        failures.run(() -> sceneMediaService.disconnect(player));
        failures.run(() -> cinematicService.disconnect(player));
        failures.run(() -> clientNoticeService.disconnect(player));
        failures.run(() -> avatarContactService.disconnect(player));
        failures.run(() -> { if (epochReset) freeTouchService.disconnect(player); else freeTouchService.negotiate(player, epoch, 0); });
        failures.run(() -> avatarConstraintService.disconnect(player));
        failures.run(() -> { if (epochReset) avatarService.disconnect(player); else avatarService.negotiate(player, epoch, Avatars.Support.none()); });
        if (animationService != null) failures.run(() -> animationService.disconnect(player));
    }

    public void switchBackend(UUID player, String backendId) {
        thread(); Wire.identity(backendId);
        var session = sessions.get(player);
        if (session == null) { connect(player, backendId); return; }
        var failures = new ExactRetirements.Failures();
        // Revoke admission before callbacks or transport can fail/reenter.
        session.state = ClientState.UNKNOWN; session.consent = false; session.visualCrypto = null;
        session.nativePackOffers.clear();
        session.nativePackBatches = false;
        teardownServices(player, session.epoch, Uis.CloseReason.BACKEND_SWITCH, true, failures);
        failures.run(() -> resetHolds(player, session));
        failures.run(() -> actions.leaveBackend(player));
        session.manifest.reset(); session.backend = backendId; session.epoch = ++epochCounter;
        session.sequence = -1; session.joined = clock.getAsLong(); session.lastProbe = 0;
        failures.run(() -> changed(player, session));
        failures.run(() -> transport.send(player, Wire.encode(new Wire.Probe())));
        failures.throwIfAny();
    }

    public void disconnect(UUID player) {
        thread(); var failures = new ExactRetirements.Failures();
        var session = sessions.remove(player);
        profileService.disconnect(player);
        if (session != null) { session.state = ClientState.UNKNOWN; session.consent = false; session.visualCrypto = null; }
        teardownServices(player, session == null ? 0 : session.epoch, null, true, failures);
        if (session != null) {
            failures.run(() -> resetHolds(player, session));
            failures.run(() -> changed(player, session));
        }
        failures.run(() -> actions.disconnect(player));
        failures.throwIfAny();
    }

    /** Shutdown helper: one viewer's transport/listener failure cannot strand the next viewer. */
    /** Plugin disable only: normal tick never waits for a worker. */
    /** Interrupt the executor from a platform shutdown hook without touching owner-thread queues. */
    public void interruptOutboundWorkers() {
        if (outboundWorkers != null) outboundWorkers.shutdownNow();
    }

    public void closeOutboundPreparation(){
        thread();
        if (physicsService != null) physicsService.close();
        if(outboundPreparation==null)return;
        var failures=new ExactRetirements.Failures();
        if(protectedOutbox!=null)failures.run(protectedOutbox::close);
        failures.run(outboundPreparation::close);failures.run(uiService::closeOutboundPreparation);failures.run(visualService::closeOutboundPreparation);
        failures.run(this::interruptOutboundWorkers);
        try{if(!outboundWorkers.awaitTermination(2,java.util.concurrent.TimeUnit.SECONDS))failures.run(()->{throw new IllegalStateException("Outbound preparation workers did not terminate within 2 seconds");});}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();failures.run(()->{throw new IllegalStateException("Interrupted outbound shutdown",interrupted);});}
        finally{failures.run(outboundPreparation::reap);if(protectedOutbox!=null)failures.run(protectedOutbox::close);}
        failures.throwIfAny();
    }

    public void disconnectAll() {
        thread(); var failures = new ExactRetirements.Failures();
        if(protectedOutbox!=null)failures.run(protectedOutbox::close);
        for (UUID player : List.copyOf(sessions.keySet())) failures.run(() -> disconnect(player));
        failures.throwIfAny();
    }

    public void receive(UUID player, byte[] data) {
        thread();
        var s = sessions.get(player);
        if (s == null) return;
        long now = clock.getAsLong();
        if (now - s.rateWindow >= 1000) {
            s.rateWindow = now;
            s.frames = 0;
            s.batchedVisualAcks = 0;
        }
        if (++s.frames > rateLimit * 3) return;
        final Wire.Packet packet;
        try {
            packet = Wire.decode(data);
        } catch (IllegalArgumentException e) {
            return;
        }
        switch (packet) {
            case Wire.ActionPickData picked when s.state == ClientState.ACTIVE && !backendUiRelay -> {try{var m=ActionPickWire.decode(picked.payload());if(m instanceof ActionPickWire.Features f&&f.epoch()==s.epoch)actionPickService.negotiate(player,s.epoch,f.version());else if(m instanceof ActionPickWire.PickedInput p)receiveInput(player,s,p.input(),now,p.pick());}catch(IllegalArgumentException invalid){}}
            case Wire.SceneButtonData buttons when s.state == ClientState.ACTIVE && !backendUiRelay -> {try{var m=SceneButtonWire.decode(buttons.payload());if(m instanceof SceneButtonWire.Control c&&c.message() instanceof ActorCollisionWire.Features f&&f.epoch()==s.epoch)sceneButtonService.negotiate(player,s.epoch,f.version());else sceneButtonService.receive(player,m);}catch(IllegalArgumentException invalid){}}
            case Wire.ActorCollisionData collision when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try {var message=ActorCollisionWire.decode(collision.payload());if(message instanceof ActorCollisionWire.Features f && f.epoch()==s.epoch)collisionService.negotiate(player,s.epoch,f.version());else if(message instanceof ActorCollisionWire.Ready r)collisionService.acknowledge(player,r);}catch(IllegalArgumentException invalid){}
            }
            case Wire.ActorControlData actor when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try { final ActorControlWire.Message message;
                    try { message=ActorControlWire.decode(actor.payload()); }
                    catch(IllegalArgumentException invalid){return;}
                    if(message instanceof ActorControlWire.Features f && actorControlService.consumeInputFreezeFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof ActorControlWire.Features f && f.epoch()==s.epoch){actorControlService.negotiate(player,s.epoch,f.version());if(f.version()==ActorControl.VERSION){actorControlService.offerInputFreeze(player,s.epoch);actorControlService.offerPeerSync(player,s.epoch);actorControlService.offerPeerSyncNoclip(player,s.epoch);}}
                    else if(message instanceof ActorControlWire.Ready ready)actorControlService.acknowledge(player,ready);
                }catch(IllegalArgumentException invalid){errors.accept(invalid);}
            }
            case Wire.ClientNoticeData notice when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try {
                    var message = ClientNoticeWire.decode(notice.payload());
                    if (message instanceof ClientNoticeWire.Features f && f.epoch() == s.epoch)
                        clientNoticeService.negotiate(player, s.epoch, f.version());
                    else if (message instanceof ClientNoticeWire.EntryFeatures f && f.epoch() == s.epoch)
                        clientNoticeService.negotiateEntries(player, s.epoch, f.enabled());
                    else if (message instanceof ClientNoticeWire.StyledEntries f && f.epoch() == s.epoch)
                        clientNoticeService.negotiateStyledEntries(player, s.epoch);
                    else if (message instanceof ClientNoticeWire.ToastGesture gesture && gesture.epoch() == s.epoch)
                        clientNoticeService.gesture(player, gesture);
                } catch (IllegalArgumentException invalid) { /* Malformed client notice frames are ignored. */ }
                catch (RuntimeException error) { errors.accept(error); }
            }
            case Wire.CinematicData cinematic when s.state == ClientState.ACTIVE && hasCinematics() -> {
                try {
                    if (CinematicWire.decode(cinematic.payload()) instanceof CinematicWire.Features features
                            && features.epoch() == s.epoch) cinematicService.negotiate(player, features);
                } catch (IllegalArgumentException invalid) { }
            }
            case Wire.SceneMediaData media when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try {final SceneMediaWire.Message message;
                    try {message=SceneMediaWire.decode(media.payload());}
                    catch(IllegalArgumentException invalid){return;}
                    if(message instanceof SceneMediaWire.Features f && f.epoch()==s.epoch)sceneMediaService.negotiate(player,s.epoch,f.version());
                    else if(message instanceof SceneMediaWire.Ready r)sceneMediaService.acknowledge(player,r);
                    else if(message instanceof SceneMediaWire.Prepared p)sceneMediaService.prepared(player,p);
                } catch(IllegalArgumentException invalid) {errors.accept(invalid);}
            }
            case Wire.AvatarConstraintData peer when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try {final AvatarConstraintWire.Message message;
                    try {message=AvatarConstraintWire.decode(peer.payload());}
                    catch(IllegalArgumentException invalid){return;}
                    if(message instanceof AvatarConstraintWire.Features f && f.epoch()==s.epoch){avatarConstraintService.negotiate(player,s.epoch,f.version());avatarConstraintService.offerRelative(player,s.epoch);avatarConstraintService.offerPoseProgram(player,s.epoch);avatarConstraintService.offerAdvancedPose(player,s.epoch);avatarConstraintService.offerRootedPose(player,s.epoch);avatarConstraintService.offerRelativeProgram(player,s.epoch);avatarConstraintService.offerAuthoredPeerBase(player,s.epoch);}
                    else if(message instanceof AvatarConstraintWire.RelativeFeatures f && f.epoch()==s.epoch)avatarConstraintService.relativeFeatures(player,s.epoch);
                    else if(message instanceof AvatarConstraintWire.Ready r)avatarConstraintService.acknowledge(player,r);
                }catch(IllegalArgumentException invalid){errors.accept(invalid);}
            }
            case Wire.FreeTouchData contact when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try{var m=FreeTouchWire.decode(contact.payload());if(m instanceof FreeTouchWire.Features f&&f.epoch()==s.epoch)freeTouchService.negotiate(player,s.epoch,f.version());else if(m instanceof FreeTouchWire.Input input)freeTouchService.receive(player,input);else if(m instanceof FreeTouchWire.VisualAck ack)freeTouchService.acknowledge(player,ack);}catch(IllegalArgumentException invalid){/* rejected without changing authority */}
            }
            case Wire.AvatarContactData contact when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try { var message=AvatarContactWire.decode(contact.payload());
                    if(message instanceof AvatarContactWire.Features f && f.epoch()==s.epoch) avatarContactService.negotiate(player,s.epoch,f.version());
                    else if(message instanceof AvatarContactWire.Intent intent) avatarContactService.receive(player,intent);
                } catch(IllegalArgumentException invalid) { /* Invalid extension never grants authority. */ }
            }
            case Wire.AvatarData avatar when s.state == ClientState.ACTIVE && !backendUiRelay -> {
                try { final AvatarWire.Message message;
                    try { message=AvatarWire.decode(avatar.payload()); }
                    catch(IllegalArgumentException invalid){return;}
                    // Always consume reserved lighting versions before general negotiate, even when invalid.
                    if(message instanceof AvatarWire.Features f && avatarConstraintService.consumeAuthoredPeerBaseFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && avatarConstraintService.consumeRelativeProgramFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && avatarConstraintService.consumeRootedFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && avatarConstraintService.consumeAdvancedFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && avatarConstraintService.consumePoseProgramFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && avatarService.consumeEquipmentLightingFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && avatarService.consumeInitialStreamFeatures(player,s.epoch,f)) { /* consumed */ }
                    else if(message instanceof AvatarWire.Features f && f.epoch()==s.epoch && f.support().version()<=Avatars.VERSION) {avatarService.negotiate(player,s.epoch,f.support());avatarService.offerInitialSource(player,s.epoch);avatarService.offerInitialStream(player,s.epoch);avatarService.offerEquipmentLighting(player,s.epoch);}
                    else if(message instanceof AvatarWire.InitialSourceFeatures f && f.epoch()==s.epoch) avatarService.initialSourceFeatures(player,s.epoch);
                    else if(message instanceof AvatarWire.Ready r && r.epoch()==s.epoch) avatarService.ready(player,r);
                    else if(message instanceof AvatarWire.AssetReady a && a.epoch()==s.epoch) avatarService.assetReady(player,a);
                    else if(message instanceof AvatarWire.Evicted e && e.epoch()==s.epoch) avatarService.evicted(player,e);
                    // Local contacts use their separately negotiated, scene-owned grant transport.
                } catch(IllegalArgumentException invalid) { errors.accept(invalid); }
            }
            case Wire.CameraData camera when s.state == ClientState.ACTIVE -> {
                try { var message = CameraWire.decode(camera.payload());
                    if (message instanceof CameraWire.Features f && f.epoch() == s.epoch) cameraService.negotiate(player,s.epoch,f.version());
                    else if (message instanceof CameraWire.Pointer pointer) cameraService.receive(player,pointer);
                } catch (IllegalArgumentException invalid) { /* Invalid extension is ignored. */ }
            }
            case Wire.Hello hello -> receiveHello(player, s, hello);
            case Wire.Consent consent when consent.epoch() == s.epoch ->
                    receiveConsent(player, s, consent);
            case Wire.Ack ack when ack.epoch() == s.epoch && s.manifest.matches(ack.revision()) ->
                    receiveAcknowledgement(player, s, ack);
            case Wire.Reset reset when reset.epoch() == s.epoch -> resetHolds(player, s);
            case Wire.Held held when held.epoch() == s.epoch && s.state == ClientState.ACTIVE ->
                    refreshHolds(s, held, now);
            case Wire.UiFeatures features when features.epoch() == s.epoch ->
                    negotiateUi(player, s, features);
            case Wire.UiAction ignored -> uiService.receive(player, packet);
            case Wire.UiClose ignored -> uiService.receive(player, packet);
            case Wire.UiReady ignored -> uiService.receive(player, packet);
            case Wire.UiInventoryOpen ignored -> uiService.receive(player, packet);
            case Wire.UiInventoryClose ignored -> uiService.receive(player, packet);
            case Wire.WorldFeatures features
                    when features.epoch() == s.epoch && s.state == ClientState.ACTIVE && s.visualCrypto != null
                            && visualService.version(player) >= 13 ->
                    worldService.negotiate(player,s.epoch,features.version(),features.nativeFormat());
            case Wire.WorldData world when s.state == ClientState.ACTIVE -> worldService.receive(player,world.payload());
            case Wire.VisualCryptoOffer offer
                    when offer.epoch() == s.epoch && s.state == ClientState.ACTIVE -> {
                try {
                    var crypto = new VisualSessionCrypto();
                    if (s.visualCrypto != null) {
                        if (mediaRetire != null) mediaRetire.accept(player);
                        visualService.disconnect(player);
                        worldService.disconnect(player);
                        if (physicsService != null) physicsService.disconnect(player);
                    }
                    crypto.establish(offer.publicKey(), s.epoch);
                    s.nativePackOffers.clear();
                    s.nativePackBatches = false;
                    s.visualReadyBatches = false;
                    s.visualCrypto = crypto;
                    transport.send(player, Wire.encode(new Wire.VisualCryptoAccept(s.epoch, crypto.publicKey())));
                    if (ModVersion.supportsCatalog(s.version)) {
                        sendCatalogControl(player, s.epoch, Wire.ResourceCatalog.INITIAL_OPEN);
                        try {
                            initialEnrollmentOpened.accept(player);
                        } catch (RuntimeException failure) {
                            errors.accept(failure);
                        }
                    }
                } catch (java.security.GeneralSecurityException invalid) { s.visualCrypto = null; }
            }
            case Wire.VisualEncrypted encrypted
                    when encrypted.epoch() == s.epoch && s.state == ClientState.ACTIVE && s.visualCrypto != null -> {
                try {
                    byte[] clear = s.visualCrypto.open(encrypted.bytes());
                    if (clear.length > 0 && (clear[0] & 0xff) == 34) {
                        var packetInside = Wire.decode(clear);
                        if (packetInside instanceof Wire.ResourceReady ready && ready.epoch() == s.epoch) {
                            visualService.resourceReady(player, ready);
                            resourceReadyListener.accept(player, ready);
                        }
                    } else if (clear.length > 0 && (clear[0] & 0xff) == 47 && physicsService != null) {
                        try {
                            var packetInside = (Wire.PhysicsData) Wire.decode(clear);
                            var physics = PhysicsWire.decode(packetInside.payload());
                            if (physics.epoch() == s.epoch && visualService.version(player) >= 13) physicsService.receive(player, physics);
                        } catch (IllegalArgumentException invalid) {
                            // An invalid physics message has no gameplay authority.
                        }
                    } else if (clear.length > 0 && (clear[0] & 0xff) == 48) {
                        try {
                            var report = (Wire.ResourceCatalog) Wire.decode(clear);
                            if (report.status() != 0 && report.epoch() == s.epoch) visualService.catalogReady(player, report);
                        } catch (IllegalArgumentException invalid) { }
                    } else if (clear.length > 0 && (clear[0] & 0xff) == MultimediaControl.TYPE) {
                        if (mediaPreference != null && ModVersion.supportsMultimedia(s.version) && visualService.version(player) >= 13) {
                            MultimediaControl.Message message = null;
                            try { message = MultimediaControl.decode(clear); }
                            catch (IllegalArgumentException invalid) { }
                            if (message instanceof MultimediaControl.Preference preference && preference.epoch() == s.epoch)
                                mediaPreference.accept(player, preference);
                        }
                    } else if (clear.length == 0 || (clear[0] & 0xff) != 47) {
                        var hashes = MeshCacheWire.decode(clear);
                        visualService.cachedHashes(player, s.epoch, hashes);
                        visualCacheListener.accept(player, hashes);
                    }
                }
                catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
                    s.visualCrypto = null;
                    if (mediaRetire != null) mediaRetire.accept(player);
                    visualService.disconnect(player);
                    if (physicsService != null) physicsService.disconnect(player);
                }
            }
            case Wire.VisualFeatures features
                    when features.epoch() == s.epoch
                            && features.version() >= 13
                            && s.visualCrypto != null
                            && features.version() <= Visuals.VERSION
                            && features.version() > visualService.version(player)
                            && s.state == ClientState.ACTIVE -> {
                boolean initial = visualService.version(player) < 13;
                sendCatalogControl(player, s.epoch, Wire.ResourceCatalog.CAPABILITY);
                // Session subscribers can offer preloaded bundles synchronously during negotiation.
                negotiateVisuals(player, s, features);
                if (initial && ModVersion.supportsCatalog(s.version))
                    sendCatalogControl(player, s.epoch, Wire.ResourceCatalog.INITIAL_SEALED);
                if (initial && mediaPreference != null && ModVersion.supportsMultimedia(s.version))
                    sendMultimedia(player, new MultimediaControl.Hello(s.epoch), () -> {});
                if (physicsService != null) transport.send(player, Wire.encode(new Wire.PhysicsData(
                        PhysicsWire.encode(new PhysicsWire.Features(s.epoch, PhysicsAbi.VERSION)))));
            }
            case Wire.ResourceCatalog features when features.status() == Wire.ResourceCatalog.NATIVE_PACK_BATCHES
                    && features.epoch() == s.epoch && s.state == ClientState.ACTIVE && s.visualCrypto != null
                    && ModVersion.supportsCatalog(s.version) -> s.nativePackBatches = true;
            case Wire.ResourceCatalog features when features.status() == Wire.ResourceCatalog.VISUAL_READY_BATCHES
                    && features.epoch() == s.epoch && s.state == ClientState.ACTIVE && s.visualCrypto != null
                    && !s.visualReadyBatches -> {
                s.visualReadyBatches = true;
                sendCatalogControl(player, s.epoch, Wire.ResourceCatalog.VISUAL_READY_BATCHES);
            }
            case Wire.AnimationRefresh refresh when canReceiveAnimation(s, refresh.epoch()) ->
                    animationService.refresh(player);
            case Wire.AnimationAssetReady asset when canReceiveAnimation(s, asset.epoch()) ->
                    receiveAnimationAsset(player, asset);
            case Wire.AnimationFeatures features
                    when canReceiveAnimation(s, features.epoch())
                            && features.schema() >= Animations.MIN_SCHEMA
                            && features.schema() <= Animations.SCHEMA ->
                    animationService.negotiate(player, s.epoch, features.schema());
            case Wire.VisualAssetReady ack
                    when ack.epoch() == s.epoch && s.state == ClientState.ACTIVE ->
                    visualService.assetReady(player, ack);
            case Wire.VisualReadyBatch batch when batch.epoch() == s.epoch && s.state == ClientState.ACTIVE
                    && s.visualCrypto != null && s.visualReadyBatches && visualService.version(player) >= 13 -> {
                if (s.batchedVisualAcks + batch.entries().size() > MAX_BATCHED_VISUAL_ACKS_PER_SECOND) return;
                s.batchedVisualAcks += batch.entries().size();
                for (var entry : batch.entries()) visualService.assetReady(player, entry);
            }
            case Wire.AudioBankReady ack
                    when ack.epoch() == s.epoch && s.state == ClientState.ACTIVE ->
                    visualService.audioBankReady(player, ack);
            case Wire.VisualResync resync
                    when resync.epoch() == s.epoch && s.state == ClientState.ACTIVE ->
                    visualService.snapshot(player);
            case Wire.Input input -> receiveInput(player, s, input, now);
            default -> {
                // Packets for the other direction or a stale connection are ignored.
            }
        }
    }

    private void sendCatalogControl(UUID player, long epoch, int status) {
        transport.send(player, Wire.encode(new Wire.ResourceCatalog(epoch, "", "", status)));
    }

    private void rememberNativePackOffer(UUID player, UUID pack) {
        var session = sessions.get(player);
        if (session != null && session.visualCrypto != null
                && session.nativePackOffers.size() < Wire.NativePackBatch.MAX_PACKS)
            session.nativePackOffers.add(pack);
    }

    /** Seal the ordinary offers already sent for a completed Paper resource queue flush. */
    public void finishNativePackBatch(UUID player) {
        thread();
        var session = sessions.get(player);
        if (session == null || session.state != ClientState.ACTIVE || session.visualCrypto == null
                || !session.nativePackBatches || session.nativePackOffers.isEmpty()) return;
        var packet = new Wire.NativePackBatch(session.epoch, List.copyOf(session.nativePackOffers));
        session.nativePackOffers.clear();
        transport.send(player, Wire.encode(packet));
    }

    public boolean supportsNativePackBatches(UUID player) {
        thread();
        var session = sessions.get(player);
        return session != null && session.state == ClientState.ACTIVE && session.visualCrypto != null
                && session.nativePackBatches && visualService.version(player) >= 13;
    }

    /** Called only for a pack control frame from the current authenticated backend. */
    public void forwardNativePackControl(UUID player, Wire.Packet packet) {
        thread();
        long epoch = switch (packet) {
            case Wire.PackExpectation expectation -> expectation.epoch();
            case Wire.NativePackBatch batch -> batch.epoch();
            default -> 0;
        };
        if (epoch != 0 && supportsNativePackBatches(player) && sessions.get(player).epoch == epoch)
            transport.send(player, Wire.encode(packet));
    }

    private void sendUiPayload(UUID player, byte[] payload) {
        if (payload.length > 0 && (payload[0] & 0xff) == 14) sendProtectedVisualRequired(player, payload);
        else transport.send(player, payload);
    }

    public void sendProtectedVisual(UUID player, byte[] payload) { trySendProtectedVisual(player,payload); }
    private boolean sendPhysics(UUID player, PhysicsWire.Message packet, boolean control, Runnable dispatched, Runnable failed) {
        byte[] payload = Wire.encode(new Wire.PhysicsData(PhysicsWire.encode(packet)));
        if (completionDispatch != null) return control
                ? completionDispatch.submitCritical(player, payload, ignored -> dispatched.run(), reason -> failed.run())
                : completionDispatch.submit(player, payload, ignored -> dispatched.run(), reason -> failed.run());
        try {
            if (!trySendProtectedVisual(player, payload)) return false;
            dispatched.run();
            return true;
        } catch (RuntimeException failure) {
            failed.run();
            return false;
        }
    }
    private void sendProtectedVisualRequired(UUID player,byte[] payload){
        if(!trySendProtectedVisual(player,payload))throw new IllegalStateException("Protected visual dispatch unavailable");
    }
    private boolean trySendProtectedVisual(UUID player,byte[] payload){
        thread();if(protectedOutbox!=null)throw new IllegalStateException("Async protected producer requires completion; synchronous bypass forbidden");var s=sessions.get(player);
        if(s==null||s.visualCrypto==null||visualService.version(player)<13)return false;
        try{transport.send(player,Wire.encode(new Wire.VisualEncrypted(s.epoch,s.visualCrypto.seal(payload))));return true;}
        catch(java.security.GeneralSecurityException|RuntimeException failure){
            // A sealed frame may have consumed a sequence or reached the client. Never retry this crypto lane.
            if(sessions.get(player)==s){
                s.visualCrypto=null;
                if(mediaRetire!=null)mediaRetire.accept(player);
                try{visualService.disconnect(player);}catch(RuntimeException cleanup){failure.addSuppressed(cleanup);}
                try{worldService.disconnect(player);}catch(RuntimeException cleanup){failure.addSuppressed(cleanup);}
            }
            throw new IllegalStateException("Protected visual channel retired after uncertain dispatch",failure);
        }
    }

    private void receiveHello(UUID player, Session session, Wire.Hello hello) {
        if (session.state != ClientState.UNKNOWN && session.state != ClientState.NOT_DETECTED)
            return;
        session.version = ModVersion.clientReleaseVersion(hello.version());
        if (hello.protocol() != Wire.PROTOCOL) {
            session.state = ClientState.INCOMPATIBLE;
            changed(player, session);
            warn(player, session);
            return;
        }
        if (!compatible(session.version, minimum)) {
            session.state = ClientState.OUTDATED;
            changed(player, session);
            warn(player, session);
            return;
        }

        // The 2.x and later release lines kept the input features introduced in 1.1.
        session.contexts = compatible(session.version, "1.1.0")
                || compatible(session.version, "2.0.0");
        session.wheel = wheelVersion(session.version);
        session.state = ClientState.CONSENT_PENDING;
        transport.send(
                player, Wire.encode(new Wire.Welcome(session.epoch, network, session.backend)));
        manifest(player, session, true);
        changed(player, session);
    }

    private void receiveConsent(UUID player, Session session, Wire.Consent consent) {
        if (!consent.allowed()) {
            var failures = new ExactRetirements.Failures();
            session.visualCrypto = null; session.consent = false; session.state = ClientState.DENIED;
            // Consent revocation is NOT an epoch reset. Failed exact Stops remain quarantined.
            teardownServices(player, session.epoch, Uis.CloseReason.CONSENT_REVOKED, false, failures);
            failures.run(() -> resetHolds(player, session));
            failures.run(() -> changed(player, session));
            failures.throwIfAny();
        } else if (!session.consent
                && (session.state == ClientState.CONSENT_PENDING
                        || session.state == ClientState.DENIED)) {
            session.consent = true;
            session.state = ClientState.CONSENT_PENDING;
            manifest(player, session, true);
            changed(player, session);
        }
    }

    private void receiveAcknowledgement(UUID player, Session session, Wire.Ack ack) {
        if (session.state == ClientState.CONSENT_PENDING && session.consent) {
            session.manifest.acknowledge(ack.revision());
            session.state = ClientState.ACTIVE;
            changed(player, session);
        } else if (session.state == ClientState.ACTIVE) {
            session.manifest.acknowledge(ack.revision());
        }
    }

    private void refreshHolds(Session session, Wire.Held held, long now) {
        for (var action : held.actions()) {
            if (session.holds.containsKey(action) && session.manifest.visible().contains(action)) {
                session.holds.put(action, now);
            }
        }
    }

    private void negotiateUi(UUID player, Session session, Wire.UiFeatures features) {
        if (features.schema() == 0) {
            uiService.disable(player, Uis.CloseReason.LOCAL_RESET);
        } else if (features.schema() >= UiDocument.MIN_SCHEMA
                && session.state == ClientState.ACTIVE) {
            int selected = uiService.negotiate(player, session.epoch, features.schema());
            transport.send(player, Wire.encode(new Wire.UiFeatures(session.epoch, selected)));
        }
    }

    private void negotiateVisuals(UUID player, Session session, Wire.VisualFeatures features) {
        int previous = visualService.version(player);
        visualService.negotiate(player, session.epoch, features.version());
        if (previous < 10 && visualService.version(player) >= 10)
            transport.send(player, Wire.encode(new Wire.AudioBankRequest(session.epoch)));
        if (previous != visualService.version(player)) changed(player, session);
    }

    private boolean canReceiveAnimation(Session session, long epoch) {
        return animationService != null
                && epoch == session.epoch
                && session.state == ClientState.ACTIVE;
    }

    private void receiveAnimationAsset(UUID player, Wire.AnimationAssetReady asset) {
        if (asset.ready()) animationService.assetReady(player, asset.hash());
        else animationService.assetMissing(player, asset.hash());
    }

    private void receiveInput(UUID player, Session session, Wire.Input input, long now) {receiveInput(player,session,input,now,null);}
    private void receiveInput(UUID player, Session session, Wire.Input input, long now,ActionPick pick) {
        if(!actionPickService.accepts(player,input,pick))return;
        if (session.state != ClientState.ACTIVE
                || input.epoch() != session.epoch
                || input.sequence() <= session.sequence
                || input.sequence() < 0
                || !session.manifest.acknowledged()) return;
        session.sequence = input.sequence();
        while (!session.inputTimes.isEmpty() && now - session.inputTimes.getFirst() >= 1000) {
            session.inputTimes.removeFirst();
        }

        boolean holdCleanup = input.type() == EventType.HOLD_END;
        if (!holdCleanup && session.inputTimes.size() >= rateLimit) return;
        if (!holdCleanup) session.inputTimes.addLast(now);

        var action = actions.definition(input.action());
        if (action == null
                || !session.manifest.visible().contains(input.action())
                || !action.events().contains(input.type())) return;
        if (input.type() == EventType.HOLD_START) {
            if (session.holds.containsKey(input.action())) return;
            session.holds.put(input.action(), now);
        }
        if (input.type() == EventType.HOLD_END && session.holds.remove(input.action()) == null)
            return;
        emit(
                new InputEvent(
                        player,
                        input.action(),
                        input.type(),
                        session.epoch,
                        input.sequence(),
                        false,pick));
    }

    static boolean wheelVersion(String version) {
        if (version.equals("1.1.0") || compatible(version, "1.1.1")
                || compatible(version, "2.0.0")) return true;
        var matcher =
                java.util.regex.Pattern.compile("1\\.1\\.0-dev\\.([0-9]+)(?:\\+.*)?")
                        .matcher(version);
        try {
            return matcher.matches() && Integer.parseInt(matcher.group(1)) >= 5;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    @Override
    public boolean supportsWheelInput(UUID player) {
        thread();
        var s = sessions.get(player);
        return s != null && s.state == ClientState.ACTIVE && s.wheel;
    }

    private static boolean compatible(String actual, String minimum) {
        try {
            String[] a = actual.split("[-+]", 2)[0].split("\\."),
                    b = minimum.split("[-+]", 2)[0].split("\\.");
            if (a.length != 3 || b.length != 3)
                return false;
            int major = Integer.parseInt(a[0]), minimumMajor = Integer.parseInt(b[0]);
            // Releases 2 through 5 share Wire.PROTOCOL and negotiate features after admission.
            if (major != minimumMajor && (minimumMajor < 2 || major > 5 || major < minimumMajor)) return false;
            for (int i = 0; i < 3; i++) {
                int d = Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]));
                if (d != 0) return d > 0;
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public void warningOnce(boolean value) {
        thread();
        warningOnce = value;
    }

    private void warn(UUID p, Session s) {
        if (!warningOnce || !s.warned) {
            s.warned = true;
            transport.warn(p, s.state);
        }
    }

    private void changed(UUID player, Session session) {
        var failures = new ExactRetirements.Failures();
        for (var listener : List.copyOf(changes)) failures.run(() -> listener.accept(
                new SessionEvent(player, session.state, session.epoch, session.backend, sessions.containsKey(player))));
        failures.report(errors);
    }

    private void emit(InputEvent event) {
        var failures = new ExactRetirements.Failures();
        for (var listener : List.copyOf(inputs)) failures.run(() -> listener.accept(event));
        failures.report(errors);
    }

    private void resetHolds(UUID player, Session session) {
        var failures = new ExactRetirements.Failures();
        for (var id : List.copyOf(session.holds.keySet())) failures.run(() -> end(player, session, id));
        failures.throwIfAny();
    }

    private void end(UUID p, Session s, ActionId id) {
        if (s.holds.remove(id) != null)
            emit(new InputEvent(p, id, EventType.HOLD_END, s.epoch, s.sequence, true));
    }

    public void manifestBudget(int bytes) {
        thread();
        actions.configureManifestBudget(bytes);
    }

    public void resourceProfileTimeouts(long idleMillis, long watchdogMillis) {
        thread();
        profileService.configureTimeouts(idleMillis, watchdogMillis);
    }

    public void tick() {
        thread(); var failures = new ExactRetirements.Failures();
        if(protectedOutbox!=null)failures.run(this::pumpConfiguredProtectedOutbox);
        if (physicsService != null) failures.run(physicsService::tick);
        if (!backendUiRelay) failures.run(profileService::tick);
        if (animationService != null) failures.run(animationService::tick);
        failures.run(visualService::tick);
        failures.run(worldService::tick);
        failures.run(cinematicService::tick);
        failures.run(cameraService::tick);
        failures.run(actorControlService::tick);
        failures.run(collisionService::tick);
        failures.run(sceneButtonService::tick);
        failures.run(sceneMediaService::tick);
        failures.run(avatarService::tick);
        failures.run(avatarContactService::tick);
        failures.run(freeTouchService::tick);
        failures.run(avatarConstraintService::tick);
        failures.run(uiService::tick);
        if(protectedOutbox!=null)failures.run(protectedOutbox::startPending);
        long now = clock.getAsLong();
        for (var entry : List.copyOf(sessions.entrySet())) {
            var player = entry.getKey(); var session = entry.getValue();
            if (session.state == ClientState.UNKNOWN
                    && now - session.joined >= 500
                    && now - session.lastProbe >= 1000
                    && now - session.joined < timeout) {
                session.lastProbe = now;
                failures.run(() -> transport.send(player, Wire.encode(new Wire.Probe())));
            }
            if (session.state == ClientState.UNKNOWN && now - session.joined >= timeout) {
                session.state = ClientState.NOT_DETECTED;
                failures.run(() -> changed(player, session));
                failures.run(() -> warn(player, session));
            }
            for (var id : List.copyOf(session.holds.keySet()))
                if (now - session.holds.get(id) >= actions.holdTimeout(id)) failures.run(() -> end(player, session, id));
        }
        failures.throwIfAny();
    }

    private void manifest(UUID player, Session session, boolean snapshot) {
        if (session.state != ClientState.ACTIVE && session.state != ClientState.CONSENT_PENDING)
            return;
        var next = actions.visibleActions(player);
        var visible = session.manifest.visible();
        var removals = visible.stream().filter(id -> !next.contains(id)).toList();
        for (var id : removals) end(player, session, id);

        var upserts =
                next.stream()
                        .filter(id -> snapshot || !visible.contains(id))
                        .map(actions::definition)
                        .toList();
        session.manifest.publish(
                player, () -> session.epoch, snapshot, upserts, removals, transport);
        visible.clear();
        visible.addAll(next);
        sendContexts(player, session);
    }

    @Override
    public void register(ActionDefinition definition) {
        register(BridgeActionCatalog.Owner.PROXY, definition);
    }

    private void register(BridgeActionCatalog.Owner owner, ActionDefinition definition) {
        thread();
        actions.register(owner, definition);
    }

    @Override
    public void update(ActionDefinition definition) {
        update(BridgeActionCatalog.Owner.PROXY, definition);
    }

    private void update(BridgeActionCatalog.Owner owner, ActionDefinition definition) {
        thread();
        actions.update(owner, definition);
        for (var entry : sessions.entrySet()) {
            var player = entry.getKey();
            var session = entry.getValue();
            if (session.manifest.visible().contains(definition.id())) {
                end(player, session, definition.id());
                session.manifest.publish(
                        player,
                        () -> session.epoch,
                        false,
                        List.of(definition),
                        List.of(),
                        transport);
            }
        }
    }

    @Override
    public void unregister(ActionId action) {
        unregister(BridgeActionCatalog.Owner.PROXY, action);
    }

    private void unregister(BridgeActionCatalog.Owner owner, ActionId action) {
        thread();
        actions.unregister(owner, action);
        actionPickService.release(action);
        for (var entry : sessions.entrySet()) manifest(entry.getKey(), entry.getValue(), false);
    }

    @Override
    public void availability(UUID player, ActionId action, boolean available) {
        availability(BridgeActionCatalog.Owner.PROXY, player, action, available);
    }

    private void availability(
            BridgeActionCatalog.Owner owner,
            UUID player,
            ActionId action,
            boolean available) {
        thread();
        actions.setAvailability(owner, player, action, available);
        var session = sessions.get(player);
        if (session != null) manifest(player, session, false);
    }

    @Override
    public ClientState state(UUID p) {
        thread();
        var s = sessions.get(p);
        return s == null ? ClientState.UNKNOWN : s.state;
    }

    private void sendContexts(UUID player, Session session) {
        if (session.contexts) {
            transport.send(
                    player,
                    Wire.encode(
                            new Wire.Contexts(
                                    session.epoch,
                                    actions.visibleContexts(session.manifest.visible()))));
        }
    }

    @Override
    public void registerContext(InputContext context) {
        thread();
        actions.registerContext(context);
        for (var entry : sessions.entrySet()) sendContexts(entry.getKey(), entry.getValue());
    }

    @Override
    public void unregisterContext(ActionId id) {
        thread();
        actions.unregisterContext(id);
        for (var entry : sessions.entrySet()) sendContexts(entry.getKey(), entry.getValue());
    }

    @Override
    public boolean supportsContexts(UUID player) {
        thread();
        var s = sessions.get(player);
        return s != null && s.contexts && s.state == ClientState.ACTIVE;
    }

    @Override
    public Set<EventType> capabilities(UUID p) {
        return state(p) == ClientState.ACTIVE ? Set.of(EventType.values()) : Set.of();
    }

    @Override
    public boolean fallbackRequired(UUID p) {
        return state(p) != ClientState.ACTIVE;
    }

    @Override
    public Subscription onInput(Consumer<InputEvent> l) {
        thread();
        inputs.add(Objects.requireNonNull(l));
        return () -> {
            thread();
            inputs.remove(l);
        };
    }

    @Override
    public Subscription onSession(Consumer<SessionEvent> l) {
        thread();
        changes.add(Objects.requireNonNull(l));
        return () -> {
            thread();
            changes.remove(l);
        };
    }
}


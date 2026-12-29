package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia;
import dev.expertbridge.api.Subscription;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Authorizes frames before handing them to the selected provider's bounded queue. */
public final class MultimediaRouter implements Multimedia, AutoCloseable {
    private static final int MAX_CHANNELS = 128;
    private static final int MAX_MEMBERS = 128;
    private static final int MAX_SOURCES = 32;
    private static final int MAX_LISTENERS = 8;
    private static final int MAX_SCREENS_PER_CHANNEL = 8;
    private static final long WINDOW = 1_000_000_000L;

    public record Delivery(UUID channel, Publication publication, Category category,
                           float gain, Position position, long revision, long audienceRevision,
                           float radius, float sourceGain) {
        public boolean playerSpeech() {
            return category == Category.SPEECH && position != null && publication.player() != null;
        }
    }

    public record ExternalVoiceRoom(UUID channel, String owner, Provider provider, boolean sharing) { }

    public interface Endpoint {
        Provider provider();
        default boolean ready() { return true; }
        void offer(Delivery delivery);
        void grant(UUID channel, Access access, Format format);
        default void videoGrant(UUID channel, Access access, Set<VideoInput> allowed) {
            grant(channel, legacyVideoAccess(access, allowed), Format.JPEG);
        }
        default boolean supportsH264() { return false; }
        default boolean supportsPcm48() { return false; }
        default void videoGrant(UUID channel, Access access, Set<VideoInput> allowed, Format preferred) {
            videoGrant(channel, access, allowed);
        }
        default void revokeVideoSource(UUID channel, UUID source, Access access, Format format) { }
        default void blockScreens(List<MultimediaData.Screen> screens) { }
        default void meshScreens(List<MultimediaData.MeshView> screens) { }
    }

    private static final Set<VideoInput> EVERY_VIDEO_INPUT = Set.of(VideoInput.values());

    private static Access legacyVideoAccess(Access access, Set<VideoInput> allowed) {
        return new Access(access.publish() && allowed.equals(EVERY_VIDEO_INPUT), access.receive());
    }

    private final Map<UUID, LiveChannel> channels = new LinkedHashMap<>();
    private final Set<LiveOwner> owners = new HashSet<>();
    private final Map<UUID, Position> positions = new HashMap<>();
    /** Main-thread platform snapshots consumed by provider workers. */
    private final Map<UUID, AudienceState> audience = new HashMap<>();
    private boolean audienceEnforced;
    private final Map<UUID, PlayerState> players = new HashMap<>();
    private final Map<UUID, Set<Medium>> availableNative = new HashMap<>();
    private java.util.function.Function<UUID, Set<Provider>> externalAvailable = ignored -> Set.of();
    private final EnumMap<Medium, Integer> demand = new EnumMap<>(Medium.class);
    private final EnumMap<Provider, Long> audioIngress = new EnumMap<>(Provider.class);
    private final EnumMap<Provider, Long> audioEgress = new EnumMap<>(Provider.class);
    private final Consumer<Medium> demandChanged;
    private final Consumer<RuntimeException> observerError;
    private final LongSupplier now;
    private long nextConsent;
    private boolean closed;

    public MultimediaRouter(Consumer<Medium> demandChanged, Consumer<RuntimeException> observerError) {
        this(demandChanged, observerError, System::nanoTime);
    }

    MultimediaRouter(Consumer<Medium> demandChanged, Consumer<RuntimeException> observerError, LongSupplier now) {
        this.demandChanged = Objects.requireNonNull(demandChanged);
        this.observerError = Objects.requireNonNull(observerError);
        this.now = Objects.requireNonNull(now);
    }

    private static final class PlayerState {
        final EnumMap<Medium, Endpoint> endpoints = new EnumMap<>(Medium.class);
        final EnumMap<Medium, Rate> inbound = new EnumMap<>(Medium.class);
        final Set<UUID> ignored = new HashSet<>();
        UUID voiceRoom;
        long voiceConsent;
        boolean muted;
        boolean deafened;
    }

    private static final class Rate {
        long start;
        long sequence = -1;
        long bytes;
        int frames;

        boolean take(Frame frame, long now) {
            if (frame.sequence() <= sequence) return false;
            if (frames == 0 || now - start >= WINDOW) {
                start = now;
                frames = 0;
                bytes = 0;
            }
            boolean audio = frame.format().medium() == Medium.AUDIO;
            int size = frame.size();
            long budget = audio ? frame.format() == Format.PCM_48K_MONO ? 120_000 : 40_000 : 3_000_000;
            // Allow small timing bursts around the 60 FPS sender cadence.
            if (frames >= (audio ? 60 : 72) || bytes + size > budget) return false;
            frames++;
            bytes += size;
            sequence = frame.sequence();
            return true;
        }
    }

    @Override public synchronized Capabilities capabilities(UUID player) {
        var state = players.get(player);
        var supported = availableNative.getOrDefault(player, Set.of());
        var audio = state == null ? null : state.endpoints.get(Medium.AUDIO);
        var provider = audio == null || !audio.ready() ? null : audio.provider();
        Set<Provider> available = new HashSet<>();
        available.addAll(externalAvailable.apply(player));
        if (supported.contains(Medium.AUDIO)) available.add(Provider.NATIVE);
        if (provider != null) available.add(provider);
        return new Capabilities(available, provider,
                supported.contains(Medium.VIDEO) || state != null && state.endpoints.containsKey(Medium.VIDEO));
    }

    public synchronized void externalAvailable(java.util.function.Function<UUID, Set<Provider>> lookup) {
        externalAvailable = Objects.requireNonNull(lookup);
    }

    public synchronized UUID selectedAudioChannel(UUID player, Endpoint endpoint) {
        var state = players.get(player);
        if (state == null || state.endpoints.get(Medium.AUDIO) != endpoint) return null;
        UUID fallback = null;
        UUID group = null;
        for (var channel : channels.values()) {
            if (channel.policy.format().medium() != Medium.AUDIO) continue;
            var access = channel.members.getOrDefault(player, Access.NONE);
            if (channel.policy.routing() == Routing.DIRECT && channel.policy.category() == Category.SPEECH
                    && channel.compatibilityGroup == null && access.receive()) return access.publish() ? channel.id : null;
            if (!access.publish()) continue;
            if (channel.policy.routing() == Routing.DIRECT) {
                if (channel.compatibilityGroup == null) return channel.id;
                group = channel.id;
                continue;
            }
            if (fallback == null) fallback = channel.id;
        }
        return group == null ? fallback : group;
    }

    public enum CompatibilityGroup { NORMAL, OPEN, ISOLATED }

    public synchronized Map<UUID, Multimedia.VoiceMenu> voiceMenus() {
        Map<UUID, Multimedia.VoiceMenu> result = new LinkedHashMap<>();
        for (LiveChannel channel : channels.values()) {
            if (channel.voiceMenu != null) result.put(channel.id, channel.voiceMenu);
        }
        return result;
    }

    /** A stock-client voice room using the same routing and membership as other Bridge channels. */
    public synchronized Channel openCompatibilityGroup(Owner owner, CompatibilityGroup mode) {
        Objects.requireNonNull(mode);
        if (!(owner instanceof LiveOwner local) || !owners.contains(local))
            throw new IllegalArgumentException("Expected a live multimedia owner");
        var channel = (LiveChannel) local.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
        channel.compatibilityGroup = mode;
        return channel;
    }

    public synchronized boolean inManagedVoiceCall(UUID player, Endpoint endpoint) {
        var state = players.get(player);
        if (state == null || state.endpoints.get(Medium.AUDIO) != endpoint) return false;
        return channels.values().stream().anyMatch(channel -> channel.policy.format().medium() == Medium.AUDIO
                && channel.policy.category() == Category.SPEECH && channel.policy.routing() == Routing.DIRECT
                && channel.compatibilityGroup == null && channel.members.containsKey(player));
    }

    private LiveChannel compatibilityGroup(UUID player) {
        var state = players.get(player);
        var endpoint = state == null ? null : state.endpoints.get(Medium.AUDIO);
        if (endpoint == null || endpoint.provider() != Provider.SIMPLE_VOICE_CHAT) return null;
        var group = channels.get(selectedAudioChannel(player, endpoint));
        return group != null && group.compatibilityGroup != null ? group : null;
    }

    private boolean compatibilityDelivery(LiveChannel channel, UUID player, UUID sender) {
        if (sender == null || channel.policy.category() != Category.SPEECH
                || channel.policy.format().medium() != Medium.AUDIO) return true;
        if (channel.compatibilityGroup != null)
            return compatibilityGroup(player) == channel && compatibilityGroup(sender) == channel;
        if (channel.policy.routing() != Routing.SPATIAL) return true;
        var receiverGroup = compatibilityGroup(player);
        var senderGroup = compatibilityGroup(sender);
        return (receiverGroup == null || receiverGroup.compatibilityGroup != CompatibilityGroup.ISOLATED)
                && (senderGroup == null || senderGroup.compatibilityGroup == CompatibilityGroup.OPEN
                    && senderGroup != receiverGroup);
    }

    /** Immutable source/receiver policy supplied by the owning platform adapter. */
    public record AudienceState(boolean spectator, Set<UUID> visibleSources) {
        public AudienceState {
            visibleSources = visibleSources == null ? Set.of() : Set.copyOf(visibleSources);
        }

    }

    /** Publishes one consistent view of all source/receiver permissions to provider workers. */
    public synchronized void replaceVoiceAudience(Map<UUID, AudienceState> snapshot) {
        if (closed) return;
        audienceEnforced = true;
        if (audience.equals(snapshot)) return;
        var changed = new HashSet<>(audience.keySet());
        changed.addAll(snapshot.keySet());
        changed.removeIf(id -> Objects.equals(audience.get(id), snapshot.get(id)));
        audience.clear();
        audience.putAll(snapshot);
        for (var channel : channels.values()) {
            if (channel.policy.format().medium() == Medium.AUDIO
                    && channel.members.keySet().stream().anyMatch(changed::contains)) channel.revision++;
        }
    }

    /** Used by stock voice menus. A connected transport alone does not grant access. */
    public synchronized boolean hasVoiceEndpoint(UUID player) {
        var state = players.get(player);
        if (state == null) return false;
        var endpoint = state.endpoints.get(Medium.AUDIO);
        return endpoint != null && endpoint.ready();
    }

    public synchronized boolean voiceAudienceAllows(UUID source, UUID receiver) {
        if (source == null) return true;
        if (!audienceEnforced) return true;
        AudienceState sourceState = audience.get(source);
        AudienceState receiverState = audience.get(receiver);
        if (sourceState == null || receiverState == null) return false;
        // GM3/spectator speech is a separate audience. A spectator listener still
        // receives ordinary speech; only the source mode constrains this direction.
        return (!sourceState.spectator() || receiverState.spectator())
                && receiverState.visibleSources().contains(source);
    }

    public synchronized ExternalVoiceRoom externalVoiceRoom(UUID player) {
        var state = players.get(player);
        if (state == null) return null;
        var endpoint = state.endpoints.get(Medium.AUDIO);
        if (endpoint == null || endpoint.provider() == Provider.NATIVE || !endpoint.ready()) return null;
        var channel = channels.get(selectedAudioChannel(player, endpoint));
        if (channel == null) return null;
        return new ExternalVoiceRoom(channel.id, channel.owner.name, endpoint.provider(),
                channel.id.equals(state.voiceRoom) && state.voiceConsent != 0);
    }

    public synchronized boolean allowExternalVoice(UUID player, UUID channel) {
        var current = externalVoiceRoom(player);
        if (current == null || !current.channel().equals(channel)) return false;
        var state = players.get(player);
        if (!current.sharing()) {
            state.voiceRoom = channel;
            state.voiceConsent = ++nextConsent;
        }
        return true;
    }

    public synchronized void revokeExternalVoice(UUID player) {
        var state = players.get(player);
        if (state != null) {
            state.voiceRoom = null;
            state.voiceConsent = 0;
        }
    }

    public synchronized long externalVoiceToken(UUID player, Endpoint endpoint, UUID channel) {
        var state = players.get(player);
        if (state == null || state.endpoints.get(Medium.AUDIO) != endpoint || endpoint.provider() == Provider.NATIVE
                || !channel.equals(state.voiceRoom) || !channel.equals(selectedAudioChannel(player, endpoint))) return 0;
        return state.voiceConsent;
    }

    public synchronized void nativeAvailable(UUID player, Set<Medium> media) {
        if (!closed) availableNative.put(player, Set.copyOf(media));
    }

    @Override public synchronized Owner owner(String pluginName) {
        if (closed) throw new IllegalStateException("Multimedia is closed");
        var name = Objects.requireNonNull(pluginName).strip().toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.length() > 64 || owners.size() >= MAX_CHANNELS)
            throw new IllegalArgumentException("Invalid multimedia owner");
        var owner = new LiveOwner(name);
        owners.add(owner);
        return owner;
    }

    public synchronized void release(String pluginName) {
        List.copyOf(owners).stream().filter(owner -> owner.name.equalsIgnoreCase(pluginName)).forEach(LiveOwner::close);
    }

    public synchronized int demand(Medium medium) { return demand.getOrDefault(medium, 0); }
    public synchronized String audioDiagnostics() { return "audio publisher frames=" + audioIngress + ", queued audio frames=" + audioEgress; }

    public synchronized Set<UUID> viewers(Medium medium) {
        var result = new HashSet<UUID>();
        for (var channel : channels.values()) {
            if (channel.policy.format().medium() != medium) continue;
            channel.members.forEach((id, access) -> { if (access.receive() || access.publish()) result.add(id); });
        }
        return Set.copyOf(result);
    }

    public synchronized void connect(UUID player, Medium medium, Endpoint endpoint) {
        if (closed) return;
        var state = players.computeIfAbsent(player, ignored -> new PlayerState());
        if (state.endpoints.put(medium, endpoint) == endpoint) return;
        if (medium == Medium.AUDIO) revokeExternalVoice(player);
        state.inbound.remove(medium);
        for (var channel : channels.values()) {
            if (channel.policy.format().medium() != medium || !channel.members.containsKey(player)) continue;
            channel.sendGrant(player, channel.members.get(player), endpoint);
            if (medium == Medium.VIDEO) channel.refreshVideoFormats(player);
        }
        if (medium == Medium.VIDEO) sendScreens(player, endpoint);
    }

    private void sendScreens(UUID viewer, Endpoint endpoint) {
        var blocks = new ArrayList<MultimediaData.Screen>();
        var meshes = new ArrayList<MultimediaData.MeshView>();
        for (var channel : channels.values()) {
            if (!channel.members.getOrDefault(viewer, Access.NONE).receive()) continue;
            for (var screen : channel.screens.values()) {
                switch (screen.description) {
                    case MultimediaData.Screen block when blocks.size() < MultimediaData.MAX_SCREENS_PER_KIND -> blocks.add(block);
                    case MultimediaData.MeshView mesh when meshes.size() < MultimediaData.MAX_SCREENS_PER_KIND -> meshes.add(mesh);
                    default -> { }
                }
            }
            if (blocks.size() == MultimediaData.MAX_SCREENS_PER_KIND && meshes.size() == MultimediaData.MAX_SCREENS_PER_KIND) break;
        }
        endpoint.blockScreens(List.copyOf(blocks));
        endpoint.meshScreens(List.copyOf(meshes));
    }

    public synchronized void disconnect(UUID player, Medium medium, Endpoint endpoint) {
        var state = players.get(player);
        if (state != null && state.endpoints.remove(medium, endpoint)) {
            if (medium == Medium.AUDIO) revokeExternalVoice(player);
            state.inbound.remove(medium);
            invalidate(player);
            if (medium == Medium.VIDEO) refreshVideoFormats(player, endpoint, false);
        }
    }

    public synchronized void videoFormatsChanged(UUID player, Endpoint endpoint) {
        refreshVideoFormats(player, endpoint, true);
    }

    private void refreshVideoFormats(UUID player, Endpoint endpoint, boolean connected) {
        if (connected && videoEndpoint(player) != endpoint) return;
        for (var channel : channels.values()) {
            var access = channel.members.get(player);
            if (access == null || channel.policy.format().medium() != Medium.VIDEO) continue;
            if (connected) channel.sendGrant(player, access, endpoint);
            channel.refreshVideoFormats(player);
        }
    }

    private Endpoint videoEndpoint(UUID player) {
        var state = players.get(player);
        return state == null ? null : state.endpoints.get(Medium.VIDEO);
    }

    public synchronized void quit(UUID player) {
        players.remove(player);
        positions.remove(player);
        audience.remove(player);
        owners.forEach(owner -> {
            owner.speechConsent.remove(player);
            owner.speechEligible.remove(player);
        });
        availableNative.remove(player);
        for (var channel : channels.values()) channel.setAccess(player, Access.NONE);
    }

    public synchronized void position(UUID player, Position position) {
        if (position == null) positions.remove(player);
        else positions.put(player, position);
    }

    public synchronized void controls(UUID player, boolean muted, boolean deafened) {
        var state = players.computeIfAbsent(player, ignored -> new PlayerState());
        if (state.muted == muted && state.deafened == deafened) return;
        state.muted = muted;
        state.deafened = deafened;
        invalidate(player);
    }

    public synchronized void ignore(UUID player, UUID sender, boolean ignored) {
        var state = players.computeIfAbsent(player, unused -> new PlayerState());
        if (ignored && state.ignored.size() < MAX_MEMBERS) state.ignored.add(sender);
        else if (!ignored) state.ignored.remove(sender);
        invalidate(player);
    }

    private void invalidate(UUID player) {
        for (var channel : channels.values()) if (channel.members.containsKey(player)) channel.revision++;
    }

    public boolean publishPlayer(UUID player, Endpoint endpoint, UUID channelId, Frame frame, boolean shareWithPlugin) {
        return publishPlayer(player, endpoint, channelId, frame, shareWithPlugin, 0, null);
    }

    public boolean publishVideo(UUID player, Endpoint endpoint, UUID channelId, Frame frame,
                                boolean shareWithPlugin, VideoInput input) {
        if (frame.format().medium() != Medium.VIDEO) return false;
        return publishPlayer(player, endpoint, channelId, frame, shareWithPlugin, 0, input);
    }

    public boolean publishExternalVoice(UUID player, Endpoint endpoint, UUID channelId, Frame frame, long consent) {
        if (frame.format().medium() != Medium.AUDIO || endpoint.provider() == Provider.NATIVE) return false;
        return publishPlayer(player, endpoint, channelId, frame, false, consent, null);
    }

    private boolean publishPlayer(UUID player, Endpoint endpoint, UUID channelId, Frame frame,
                                  boolean shareWithPlugin, long consent, VideoInput input) {
        var medium = frame.format().medium();
        boolean h264 = frame.format() == Format.H264_IDR;
        long videoRevision = 0;
        if (h264) {
            synchronized (this) {
                var channel = channels.get(channelId);
                var state = players.get(player);
                if (!canPublishPlayer(player, endpoint, channel, state, frame.format(), input)
                        || !state.inbound.computeIfAbsent(medium, ignored -> new Rate()).take(frame, now.getAsLong()))
                    return false;
                videoRevision = channel.revision;
            }
            // An IDR can contain a large slice. Scan it without holding the lock used by voice delivery.
            if (!H264AccessUnit.valid(frame.payload())) return false;
        }
        List<Consumer<Publication>> listeners;
        Publication publication;
        synchronized (this) {
            var channel = channels.get(channelId);
            var state = players.get(player);
            if (!canPublishPlayer(player, endpoint, channel, state, frame.format(), input)) return false;
            if (h264 ? channel.revision != videoRevision
                    : !state.inbound.computeIfAbsent(medium, ignored -> new Rate()).take(frame, now.getAsLong())) return false;
            if (medium == Medium.AUDIO) audioIngress.merge(endpoint.provider(), 1L, Long::sum);
            if (channel.speechActivity != null) channel.noteSpeech(player, frame);
            publication = new Publication(player, player, frame);
            channel.deliver(publication, positions.get(player));
            if (channel.compatibilityGroup == CompatibilityGroup.OPEN) {
                for (var proximity : channels.values()) {
                    if (proximity.policy.category() == Category.SPEECH && proximity.policy.routing() == Routing.SPATIAL
                            && proximity.policy.format().medium() == Medium.AUDIO
                            && proximity.members.getOrDefault(player, Access.NONE).publish()) {
                        proximity.deliver(publication, positions.get(player));
                        break;
                    }
                }
            }
            boolean shared = endpoint.provider() == Provider.NATIVE ? shareWithPlugin
                    : consent != 0 && consent == state.voiceConsent && channel.id.equals(state.voiceRoom);
            listeners = shared ? new ArrayList<>(channel.listeners) : null;
            if (medium == Medium.AUDIO && channel.policy.category() == Category.SPEECH
                    && (!channel.speechProcessors.isEmpty() || shared && !channel.speechDelegates.isEmpty())) {
                for (var owner : owners) {
                    if (owner.speechObserver != null
                            && (channel.speechProcessors.contains(owner.name) && owner.speechEligible.contains(player)
                                || shared && channel.speechDelegates.contains(owner.name) && owner.speechConsent.contains(player))) {
                        if (listeners == null) listeners = new ArrayList<>();
                        listeners.add(owner.speechObserver);
                    }
                }
            }
        }
        if (listeners != null) observe(listeners, legacyAudio(publication));
        return true;
    }

    private boolean canPublishPlayer(UUID player, Endpoint endpoint, LiveChannel channel, PlayerState state,
                                     Format format, VideoInput input) {
        var medium = format.medium();
        if (channel == null || state == null || channel.policy.format().medium() != medium
                || state.endpoints.get(medium) != endpoint || !channel.members.getOrDefault(player, Access.NONE).publish()
                || medium == Medium.AUDIO && state.muted || !channel.acceptsPosition(positions.get(player))) return false;
        if (medium == Medium.VIDEO && !channel.permitsVideoInput(player, input)) return false;
        if (format == Format.H264_IDR && (input == null || !channel.h264Available(player))) return false;
        if (format == Format.PCM_48K_MONO
                && (!endpoint.supportsPcm48() || channel.policy.category() != Category.SPEECH)) return false;
        return endpoint.provider() == Provider.NATIVE || channel.id.equals(selectedAudioChannel(player, endpoint));
    }

    private static Publication legacyAudio(Publication publication) {
        return publication.frame().format() == Format.PCM_48K_MONO
                ? new Publication(publication.source(), publication.player(), VoicePcm.legacy(publication.frame())) : publication;
    }

    public synchronized boolean canDeliver(UUID player, Endpoint endpoint, Delivery delivery) {
        var channel = channels.get(delivery.channel());
        var source = delivery.publication();
        if (channel == null || channel.revision != delivery.revision()
                || channel.audiences.getOrDefault(player, Audience.DEFAULT).revision() != delivery.audienceRevision()) return false;
        var state = players.get(player);
        var program = source.player() == null ? channel.sources.get(source.source()) : null;
        var position = source.player() == null ? program == null ? null : program.position : positions.get(source.player());
        return state != null && state.endpoints.get(source.frame().format().medium()) == endpoint
                && channel.members.getOrDefault(player, Access.NONE).receive()
                && (source.frame().format().medium() != Medium.AUDIO || voiceAudienceAllows(source.player(), player))
                && compatibilityDelivery(channel, player, source.player())
                && (source.frame().format() != Format.H264_IDR || endpoint.supportsH264())
                && (source.player() != null || program != null) && channel.gain(position, positions.get(player)) > 0;
    }

    private void observe(List<Consumer<Publication>> listeners, Publication publication) {
        for (var listener : listeners) {
            try { listener.accept(publication); }
            catch (RuntimeException failure) { observerError.accept(failure); }
        }
    }

    private void changeDemand(Medium medium, int delta) {
        int previous = demand.getOrDefault(medium, 0);
        int next = previous + delta;
        if (next == 0) demand.remove(medium);
        else demand.put(medium, next);
        if (previous == 0 || next == 0) demandChanged.accept(medium);
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        List.copyOf(owners).forEach(LiveOwner::close);
        players.clear();
        positions.clear();
        audience.clear();
        availableNative.clear();
    }

    private final class LiveOwner implements Owner {
        final String name;
        final Set<LiveChannel> owned = new HashSet<>();
        final Set<UUID> speechConsent = new HashSet<>();
        final Set<UUID> speechEligible = new HashSet<>();
        Consumer<Publication> speechObserver;

        LiveOwner(String name) { this.name = name; }

        @Override public Channel open(Policy policy) {
            synchronized (MultimediaRouter.this) {
                if (!owners.contains(this) || channels.size() >= MAX_CHANNELS)
                    throw new IllegalStateException("Multimedia channel unavailable");
                var channel = new LiveChannel(this, Objects.requireNonNull(policy));
                owned.add(channel);
                channels.put(channel.id, channel);
                changeDemand(policy.format().medium(), 1);
                return channel;
            }
        }

        @Override public Subscription observeSpeech(Consumer<Publication> consumer) {
            synchronized (MultimediaRouter.this) {
                if (!owners.contains(this) || speechObserver != null)
                    throw new IllegalStateException("Speech observer unavailable");
                Consumer<Publication> observer = Objects.requireNonNull(consumer)::accept;
                speechObserver = observer;
                return () -> {
                    synchronized (MultimediaRouter.this) {
                        if (speechObserver == observer) {
                            speechObserver = null;
                            speechConsent.clear();
                            speechEligible.clear();
                        }
                    }
                };
            }
        }

        @Override public void speechEligible(UUID player, boolean eligible) {
            Objects.requireNonNull(player);
            synchronized (MultimediaRouter.this) {
                if (!eligible) speechEligible.remove(player);
                else if (speechObserver != null && speechEligible.size() < MAX_MEMBERS) speechEligible.add(player);
            }
        }

        @Override public void speechConsent(UUID player, boolean allowed) {
            Objects.requireNonNull(player);
            synchronized (MultimediaRouter.this) {
                if (!allowed) speechConsent.remove(player);
                else if (speechObserver != null && speechConsent.size() < MAX_MEMBERS) speechConsent.add(player);
            }
        }

        @Override public void close() {
            synchronized (MultimediaRouter.this) {
                if (owners.remove(this)) {
                    speechObserver = null;
                    speechConsent.clear();
                    speechEligible.clear();
                    List.copyOf(owned).forEach(LiveChannel::close);
                }
            }
        }
    }

    private record Audience(Set<UUID> excluded, long revision) {
        static final Audience DEFAULT = new Audience(Set.of(), 0);
    }

    private static final class SpeechPulse {
        long sampled;
        long audible;
        boolean heard;
    }

    private final class LiveChannel implements Channel {
        private Multimedia.VoiceMenu voiceMenu;

        @Override public void voiceMenu(Multimedia.VoiceMenu menu) {
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (menu != null && (policy.format().medium() != Medium.AUDIO || policy.routing() != Routing.DIRECT
                        || policy.category() != Category.SPEECH || compatibilityGroup != null)) {
                    throw new IllegalStateException("A voice menu requires a direct speech channel");
                }
                voiceMenu = menu;
            }
        }
        final UUID id = UUID.randomUUID();
        final LiveOwner owner;
        final Policy policy;
        final Map<UUID, Access> members = new HashMap<>();
        final Map<UUID, Audience> audiences = new HashMap<>();
        final Map<UUID, Set<VideoInput>> videoLimits = new HashMap<>();
        final Map<UUID, LiveSource> sources = new HashMap<>();
        final Map<UUID, LiveScreen> screens = new LinkedHashMap<>();
        final List<Consumer<Publication>> listeners = new ArrayList<>();
        Map<UUID, SpeechPulse> speechActivity;
        Set<String> speechDelegates = Set.of();
        Set<String> speechProcessors = Set.of();
        long revision;
        CompatibilityGroup compatibilityGroup;

        LiveChannel(LiveOwner owner, Policy policy) { this.owner = owner; this.policy = policy; }

        @Override public UUID id() { return id; }
        @Override public Policy policy() { return policy; }

        @Override public void trackSpeaking(boolean enabled) {
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (!enabled) speechActivity = null;
                else if (speechActivity == null && policy.format().medium() == Medium.AUDIO
                        && policy.routing() == Routing.DIRECT && policy.category() == Category.SPEECH
                        && compatibilityGroup == null) speechActivity = new HashMap<>();
            }
        }

        void noteSpeech(UUID player, Frame frame) {
            long time = now.getAsLong();
            var pulse = speechActivity.get(player);
            if (pulse == null) {
                pulse = new SpeechPulse();
                speechActivity.put(player, pulse);
            } else if (time - pulse.sampled < 80_000_000L) return;
            pulse.sampled = time;
            if (VoicePcm.hasSpeechEnergy(frame.payload())) {
                pulse.audible = time;
                pulse.heard = true;
            }
        }

        @Override public Access effectiveAudioAccess(UUID player) {
            synchronized (MultimediaRouter.this) {
                var access = members.get(player);
                var state = players.get(player);
                if (policy.format().medium() != Medium.AUDIO || access == null || state == null
                        || !state.endpoints.containsKey(Medium.AUDIO)) return null;
                return new Access(access.publish() && !state.muted, access.receive() && !state.deafened);
            }
        }

        @Override public Set<UUID> activeSpeakers(UUID viewer) {
            synchronized (MultimediaRouter.this) {
                if (speechActivity == null || !members.containsKey(viewer)) return Set.of();
                long time = now.getAsLong();
                var viewerState = players.get(viewer);
                boolean canHear = viewerState != null && !viewerState.deafened && members.get(viewer).receive();
                var excluded = audiences.getOrDefault(viewer, Audience.DEFAULT).excluded();
                var result = new HashSet<UUID>();
                speechActivity.forEach((source, pulse) -> {
                    if (!pulse.heard || time - pulse.audible >= 650_000_000L) return;
                    var sourceState = players.get(source);
                    if (sourceState == null || sourceState.muted || !sourceState.endpoints.containsKey(Medium.AUDIO)) return;
                    if (viewer.equals(source) || canHear && !excluded.contains(source) && !viewerState.ignored.contains(source)
                            && voiceAudienceAllows(source, viewer)) result.add(source);
                });
                return Set.copyOf(result);
            }
        }

        @Override public void access(UUID player, Access access) {
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                setAccess(Objects.requireNonNull(player), Objects.requireNonNull(access));
            }
        }

        @Override public void access(UUID player, Access access, Set<UUID> excludedPublishers) {
            var excluded = Set.copyOf(excludedPublishers);
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                setAccess(Objects.requireNonNull(player), Objects.requireNonNull(access));
                updateAudience(player, access, excluded);
            }
        }

        @Override public void videoAccess(UUID player, Access access, Set<VideoInput> allowedInputs, Set<UUID> excludedPublishers) {
            Objects.requireNonNull(player);
            Objects.requireNonNull(access);
            var allowed = Set.copyOf(allowedInputs);
            var excluded = Set.copyOf(excludedPublishers);
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (policy.format().medium() != Medium.VIDEO) throw new IllegalArgumentException("Not a video channel");
                setAccess(player, access, allowed);
                updateAudience(player, access, excluded);
            }
        }

        private void updateAudience(UUID player, Access access, Set<UUID> excluded) {
            if (!access.receive()) return;
            var audience = audiences.getOrDefault(player, Audience.DEFAULT);
            if (audience.excluded().equals(excluded)) return;
            audiences.put(player, new Audience(excluded, audience.revision() + 1));
            if (policy.format().medium() == Medium.VIDEO) {
                members.forEach((sender, grant) -> {
                    if (grant.publish() && excluded.contains(sender) && !audience.excluded().contains(sender))
                        revokeVideoSource(player, sender, access);
                });
            }
        }

        private Set<VideoInput> videoInputs(UUID player) {
            return videoLimits.getOrDefault(player, EVERY_VIDEO_INPUT);
        }

        private boolean permitsVideoInput(UUID player, VideoInput input) {
            var allowed = videoInputs(player);
            return input == null ? allowed.equals(EVERY_VIDEO_INPUT) : allowed.contains(input);
        }

        void setAccess(UUID player, Access access) {
            setAccess(player, access, videoInputs(player));
        }

        private void setAccess(UUID player, Access access, Set<VideoInput> allowed) {
            var previous = members.getOrDefault(player, Access.NONE);
            var oldInputs = previous.publish() ? videoInputs(player) : Set.<VideoInput>of();
            var newInputs = access.publish() ? allowed : Set.<VideoInput>of();
            if (previous.equals(access) && oldInputs.equals(newInputs)) return;
            if (!access.receive()) audiences.remove(player);
            if (!access.publish() && speechActivity != null) speechActivity.remove(player);
            if (access.equals(Access.NONE)) members.remove(player);
            else {
                if (members.size() >= MAX_MEMBERS && !members.containsKey(player))
                    throw new IllegalStateException("Multimedia channel is full");
                members.put(player, access);
            }
            revision++;
            var state = players.get(player);
            if (state != null && !access.publish() && id.equals(state.voiceRoom)) revokeExternalVoice(player);
            var endpoint = state == null ? null : state.endpoints.get(policy.format().medium());
            if (policy.format().medium() == Medium.VIDEO) {
                if (!access.publish() || newInputs.equals(EVERY_VIDEO_INPUT)) videoLimits.remove(player);
                else videoLimits.put(player, newInputs);
                if (!newInputs.containsAll(oldInputs) && channels.containsKey(id)) revokeVideoSource(player);
            }
            if (endpoint != null) {
                sendGrant(player, access, endpoint);
                if (!screens.isEmpty() && previous.receive() != access.receive()) sendScreens(player, endpoint);
            }
            if (policy.format().medium() == Medium.VIDEO && previous.receive() != access.receive() && channels.containsKey(id))
                refreshVideoFormats(player);
        }

        private boolean h264Available(UUID publisher) {
            var sender = videoEndpoint(publisher);
            if (sender == null || !sender.supportsH264()) return false;
            boolean foundViewer = false;
            for (var viewer : members.entrySet()) {
                if (viewer.getKey().equals(publisher) || !viewer.getValue().receive()) continue;
                var endpoint = videoEndpoint(viewer.getKey());
                if (endpoint == null) continue;
                if (!endpoint.supportsH264()) return false;
                foundViewer = true;
            }
            return foundViewer;
        }

        private void refreshVideoFormats(UUID changed) {
            members.forEach((player, access) -> {
                if (player.equals(changed) || !access.publish()) return;
                var endpoint = videoEndpoint(player);
                if (endpoint != null && endpoint.supportsH264()) sendGrant(player, access, endpoint);
            });
        }

        private void sendGrant(UUID player, Access access, Endpoint endpoint) {
            if (policy.format().medium() == Medium.VIDEO)
                endpoint.videoGrant(id, access, access.publish() ? videoInputs(player) : Set.of(),
                        access.publish() && h264Available(player) ? Format.H264_IDR : Format.JPEG);
            else endpoint.grant(id, access, endpoint.supportsPcm48() && policy.category() == Category.SPEECH
                    ? Format.PCM_48K_MONO : policy.format());
        }

        void revokeVideoSource(UUID source) {
            members.forEach((viewer, access) -> revokeVideoSource(viewer, source, access));
        }

        void revokeVideoSource(UUID viewer, UUID source, Access access) {
            if (!access.receive() || viewer.equals(source)) return;
            var state = players.get(viewer);
            var endpoint = state == null ? null : state.endpoints.get(Medium.VIDEO);
            if (endpoint != null) endpoint.revokeVideoSource(id, source,
                    legacyVideoAccess(access, videoInputs(viewer)), policy.format());
        }

        @Override public Source source() {
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (sources.size() >= MAX_SOURCES) throw new IllegalStateException("Channel source budget");
                var source = new LiveSource(this);
                sources.put(source.id, source);
                return source;
            }
        }

        @Override public Screen screen(BlockScreen placement, UUID source) {
            return addScreen(new MultimediaData.Screen(id, UUID.randomUUID(), source, Objects.requireNonNull(placement)));
        }

        @Override public Screen meshScreen(MeshScreen target, UUID source) {
            return addScreen(new MultimediaData.MeshView(id, UUID.randomUUID(), source, Objects.requireNonNull(target)));
        }

        private Screen addScreen(MultimediaData.Presentation presentation) {
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (policy.format().medium() != Medium.VIDEO) throw new IllegalArgumentException("Not a video channel");
                if (screens.size() == MAX_SCREENS_PER_CHANNEL) throw new IllegalStateException("Channel screen budget");
                var screen = new LiveScreen(this, presentation);
                screens.put(screen.id(), screen);
                refreshScreens();
                return screen;
            }
        }

        private void refreshScreens() {
            members.forEach((viewer, access) -> {
                var state = players.get(viewer);
                var endpoint = state == null ? null : state.endpoints.get(Medium.VIDEO);
                if (access.receive() && endpoint != null) sendScreens(viewer, endpoint);
            });
        }

        @Override public void speechProcessors(Set<String> plugins) {
            setSpeechDelegation(plugins, true);
        }

        @Override public void speechDelegates(Set<String> plugins) {
            setSpeechDelegation(plugins, false);
        }

        private void setSpeechDelegation(Set<String> plugins, boolean processing) {
            var names = Set.copyOf(plugins);
            if (names.size() > MAX_LISTENERS || names.stream().anyMatch(name -> !name.matches("[a-zA-Z0-9_.-]{1,64}")))
                throw new IllegalArgumentException("Invalid speech delegate names");
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (policy.format().medium() != Medium.AUDIO || policy.category() != Category.SPEECH)
                    throw new IllegalArgumentException("Speech delegates require a speech channel");
                var normalized = names.stream().map(name -> name.toLowerCase(Locale.ROOT))
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
                if (processing) speechProcessors = normalized;
                else speechDelegates = normalized;
            }
        }

        @Override public Subscription subscribe(Consumer<Publication> consumer) {
            synchronized (MultimediaRouter.this) {
                ensureOpen();
                if (listeners.size() >= MAX_LISTENERS) throw new IllegalStateException("Channel subscription budget");
                Consumer<Publication> subscription = Objects.requireNonNull(consumer)::accept;
                listeners.add(subscription);
                return () -> { synchronized (MultimediaRouter.this) { listeners.remove(subscription); } };
            }
        }

        @Override public void close() {
            synchronized (MultimediaRouter.this) {
                if (!channels.remove(id, this)) return;
                for (var player : List.copyOf(members.keySet())) setAccess(player, Access.NONE);
                screens.clear();
                sources.clear();
                listeners.clear();
                speechActivity = null;
                owner.owned.remove(this);
                changeDemand(policy.format().medium(), -1);
            }
        }

        private boolean acceptsPosition(Position position) {
            return policy.routing() != Routing.SPATIAL || position != null;
        }

        void deliver(Publication publication, Position position) {
            Publication legacy = null;
            for (var entry : members.entrySet()) {
                var id = entry.getKey();
                if (!entry.getValue().receive() || id.equals(publication.player())) continue;
                var state = players.get(id);
                var audience = audiences.getOrDefault(id, Audience.DEFAULT);
                if (state == null || policy.format().medium() == Medium.AUDIO && state.deafened
                        || !compatibilityDelivery(this, id, publication.player())
                        || policy.format().medium() == Medium.AUDIO && !voiceAudienceAllows(publication.player(), id)
                        || publication.player() != null && (state.ignored.contains(publication.player())
                            || audience.excluded().contains(publication.player()))) continue;
                var endpoint = state.endpoints.get(policy.format().medium());
                if (endpoint == null || publication.frame().format() == Format.H264_IDR && !endpoint.supportsH264()) continue;
                float gain = gain(position, positions.get(id));
                if (gain > 0) {
                    if (policy.format().medium() == Medium.AUDIO) audioEgress.merge(endpoint.provider(), 1L, Long::sum);
                    boolean adapt = publication.frame().format() == Format.PCM_48K_MONO && !endpoint.supportsPcm48();
                    if (adapt && legacy == null) legacy = legacyAudio(publication);
                    endpoint.offer(new Delivery(this.id, adapt ? legacy : publication, policy.category(), gain,
                            policy.routing() == Routing.SPATIAL ? position : null, revision, audience.revision(),
                            (float) policy.radius(), policy.gain()));
                }
            }
        }

        private float gain(Position source, Position viewer) {
            if (policy.routing() != Routing.SPATIAL) return policy.gain();
            if (source == null || viewer == null || !source.dimension().equals(viewer.dimension())) return 0;
            var dx = source.x() - viewer.x();
            var dy = source.y() - viewer.y();
            var dz = source.z() - viewer.z();
            return (float) (policy.gain() * Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy + dz * dz) / policy.radius()));
        }

        private void ensureOpen() {
            if (!channels.containsKey(id)) throw new IllegalStateException("Multimedia channel closed");
        }
    }

    private final class LiveScreen implements Screen {
        final LiveChannel channel;
        final MultimediaData.Presentation description;

        LiveScreen(LiveChannel channel, MultimediaData.Presentation description) {
            this.channel = channel;
            this.description = description;
        }

        @Override public UUID id() { return description.id(); }

        @Override public void close() {
            synchronized (MultimediaRouter.this) {
                if (channel.screens.remove(id(), this)) channel.refreshScreens();
            }
        }
    }

    private final class LiveSource implements Source {
        final UUID id = UUID.randomUUID();
        final LiveChannel channel;
        final Rate rate = new Rate();
        Position position;

        LiveSource(LiveChannel channel) { this.channel = channel; }
        @Override public UUID id() { return id; }
        @Override public void position(Position position) {
            synchronized (MultimediaRouter.this) { this.position = Objects.requireNonNull(position); }
        }
        @Override public boolean publish(Frame frame) {
            List<Consumer<Publication>> listeners;
            var publication = new Publication(id, null, frame);
            synchronized (MultimediaRouter.this) {
                if (!channel.sources.containsKey(id) || frame.format() != channel.policy.format()
                        || !channel.acceptsPosition(position) || !rate.take(frame, now.getAsLong())) return false;
                channel.deliver(publication, position);
                listeners = List.copyOf(channel.listeners);
            }
            observe(listeners, publication);
            return true;
        }
        @Override public void close() {
            synchronized (MultimediaRouter.this) {
                if (channel.sources.remove(id, this) && channel.policy.format().medium() == Medium.VIDEO)
                    channel.revokeVideoSource(id);
            }
        }
    }

}

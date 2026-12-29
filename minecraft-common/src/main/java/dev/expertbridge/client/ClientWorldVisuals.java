package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import dev.expertbridge.core.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Isolated, epoch-owned client world renderer. Every frame is decoded before any operation applies. */
public final class ClientWorldVisuals {
    private static final long BLOCK_RECONFIRM_MILLIS = 12000;
    private record Definition(String hash,int bytes,WorldProgramRuntime.Compiled compiled,boolean cached) {}
    private record CachePlan(long ticket, ArrayDeque<String> pending, List<String> installed) {}
    private static final class CommitFailure extends RuntimeException {
        final UUID scope;final long generation;
        CommitFailure(Frame frame,Throwable cause){super(cause);scope=frame.scope();generation=frame.generation();}
    }
    private static final class Node {
        final Entity entity;NativeWorldPackets.Template template;int emitter=-1;
        Vec3 requested;float requestedYaw,requestedPitch;
        Node(Entity entity,NativeWorldPackets.Template template){this.entity=entity;this.template=template;requested=entity.position();}
    }
    private static final class Scope {
        final UUID id;long generation,deadline,frameTick=-1;State state;
        boolean residentBlocks;
        long confirmationDeadline;
        long sampledMillis,sampledTicks,lastTicket,particleEvents,requestedParticles,lastProgramTick;
        final Map<UUID,Node> nodes=new LinkedHashMap<>();
        final Map<Integer,Long> samples=new HashMap<>();
        UUID[] displayIds;
        Scope(UUID id){this.id=id;}
    }
    private static final WorldAssembly assembly=new WorldAssembly();
    // Encoded programs only. Render objects and the world's registry never survive a session.
    // Keep only the immutable, verified description across joins. The native
    // palette still needs the target world's registry and is rebuilt on install.
    private record CachedProgram(Program program, int wireSize) {}
    private static final AvatarAssetCache<CachedProgram> programCache = new AvatarAssetCache<>(256, 8 * 1024 * 1024);
    private static final Map<ActionId,Definition> programs=new LinkedHashMap<>();
    private static final Map<UUID,Scope> scopes=new LinkedHashMap<>();
    private static final Map<UUID,Long> generations=new LinkedHashMap<>();
    private static ClientLevel level;
    private static final WorldPresentationClock sourceClock = new WorldPresentationClock();
    private static long epoch,received,sequence,lastTrace;
    private static long acceptedFrames,acceptedStates,particleEvents,requestedParticles,rejectedTransfers,runtimeFaults;
    private static int programBytes;
    private static boolean announced;
    private static Boolean reportedFirstPerson;
    private static String programCacheScope = "";
    private static long cacheUntil;
    private static boolean inventorySent;
    private static CachePlan cachePlan;
    private ClientWorldVisuals() {}

    public static void reset(long nextEpoch) {
        reset(nextEpoch, false);
    }

    static void recover(long nextEpoch) {
        reset(nextEpoch, level != null && level == Minecraft.getInstance().level);
    }

    private static void reset(long nextEpoch, boolean keepBlocks) {
        long deadline = now() + BLOCK_RECONFIRM_MILLIS;
        for (var scope : List.copyOf(scopes.values())) {
            if (keepBlocks && scope.residentBlocks) {
                if (scope.confirmationDeadline == 0) scope.confirmationDeadline = deadline;
                scope.frameTick = -1;
            } else remove(scope.id, "epoch");
        }
        if (!keepBlocks) {
            if (level != null) cacheUntil = now() + 120_000L;
            ClientBlockModels.reset(level);
            sourceClock.reset();
            level = null;
        }
        WorldRenderStates.reset();
        generations.clear();programs.clear();assembly.clear();programBytes=0;
        epoch=nextEpoch;received=sequence=0;announced=false;reportedFirstPerson=null;WorldTrace.flush();
        cachePlan = null;
        inventorySent = false;
        acceptedFrames=acceptedStates=particleEvents=requestedParticles=rejectedTransfers=runtimeFaults=0;
    }
    static void expireStandby() {
        if (cacheUntil != 0 && now() >= cacheUntil) {
            programCache.clear();
            programCacheScope = "";
            cacheUntil = 0;
            ClientBlockModels.expireTemplates();
        }
    }

    public static void tick() {
        var mc=Minecraft.getInstance();
        if(level!=null&&level!=mc.level) {
            long oldSequence=sequence;reset(ClientBridge.epoch());sequence=oldSequence;
        }
        long now=now();
        for (var scope : List.copyOf(scopes.values())) {
            if (scope.confirmationDeadline != 0 && scope.confirmationDeadline <= now) remove(scope.id, "recovery expired");
            else if (!scope.residentBlocks && scope.deadline <= now) remove(scope.id, "lease");
        }
        if(!ClientBridge.active()||mc.level==null||mc.player==null) {
            if (level != null) ClientBlockModels.tick(level);
            return;
        }
        level=mc.level;
        if(!announced) {
            if (!ClientBridge.visualFeaturesAdvertised()) return;
            // Capability is advertised only with a real world registry and native render factories.
            try {
                for(var kind:DisplayKind.values())NativeWorldPackets.create(level,kind).discard();
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldVisuals.NATIVE_FORMAT));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.PROGRAM_RETIREMENT));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,PlayerImprint.FEATURE));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.BLOCK_MODELS));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.BLOCK_MODEL_RESIDENCY));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.FRAGMENT_CLOCK));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.BLOCK_ANIMATIONS));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.BLOCK_DETAILS));
                ClientBridge.send(new Wire.WorldFeatures(epoch,WorldVisuals.VERSION,WorldWire.BLOCK_FRAME_PALETTE));
                announced=true;
                String scope = ClientBridge.network.equals("standalone") ? ClientBridge.cacheScope() : "";
                if (!scope.equals(programCacheScope) || cacheUntil != 0 && now >= cacheUntil) {
                    programCache.clear();
                    programCacheScope = scope;
                }
                cacheUntil = 0;
                if (!scope.isEmpty() && programCache.size() != 0) {
                    var hashes = List.copyOf(programCache.keys());
                    ClientBridge.send(new Wire.WorldFeatures(epoch, WorldVisuals.VERSION, WorldWire.PROGRAM_CACHE));
                    inventorySent = true;
                    send(new WorldWire.ProgramInventory(hashes));
                    if (Boolean.getBoolean("expertbridge.lab"))
                        System.out.println("BRIDGE_WORLD_PROGRAM_CACHE offered=" + hashes.size());
                }
            } catch(RuntimeException|LinkageError unavailable){return;}
        }
        boolean firstPerson=mc.options.getCameraType().isFirstPerson()
                && !mc.gameRenderer.getMainCamera().isDetached() && mc.getCameraEntity()==mc.player;
        if(reportedFirstPerson==null || reportedFirstPerson!=firstPerson) {
            send(new WorldWire.Camera(firstPerson));reportedFirstPerson=firstPerson;
        }
        for(var expired:assembly.expired(now))feedback(expired.ticket(),null,"",false,"Incomplete frame expired");
        applyCachedPrograms();
        ClientBlockModels.tick(level);
        if(now-lastTrace>=1000){lastTrace=now;WorldTrace.flush();}
    }

    public static void receive(byte[] bytes) {
        if(!announced||level==null)return;
        final WorldWire.Envelope envelope;
        try{envelope=WorldWire.decode(bytes);}catch(IllegalArgumentException invalid){return;}
        if(envelope.epoch()!=epoch||envelope.sequence()<=received)return;
        received=envelope.sequence();
        if(envelope.message() instanceof WorldWire.Fragment fragment) {
            long receivedAt = now();
            if (envelope.sourceTickMillis() >= 0) sourceClock.confirm(envelope.sourceTickMillis(), receivedAt);
            WorldAssembly.Completed complete=null;
            try {
                complete=assembly.accept(fragment,receivedAt);if(complete==null)return;
                ActionId id=null;
                switch(complete.kind()) {
                    case PROGRAM -> {
                        var program = (Program) complete.value();
                        id = program.id();
                        define(program, complete.hash(), fragment.totalBytes(), false);
                        if (!programCacheScope.isEmpty() && !programCache.containsKey(complete.hash()))
                            programCache.put(complete.hash(), new CachedProgram(program, fragment.totalBytes()),
                                    256 + 2 * fragment.totalBytes(),
                                    ignored -> false, ignored -> {});
                    }
                    case FRAME -> frame((Frame)complete.value());
                    case STATE -> state((State)complete.value(),complete.ticket());
                }
                feedback(complete.ticket(),id,id==null?"":complete.hash(),true,"");
            } catch(RuntimeException|LinkageError invalid) {
                rejectedTransfers++;
                if(invalid instanceof CommitFailure committed) {
                    runtimeFaults++;
                    remove(committed.scope,"commit failure");
                    send(new WorldWire.Fault(committed.scope,committed.generation,"Native commit failed; application uncertain"));
                    return;
                }
                ActionId id=complete!=null&&complete.value() instanceof Program p?p.id():null;
                feedback(fragment.ticket(),id,id==null?"":fragment.hash(),false,reason(invalid));
            }
        } else if (envelope.message() instanceof WorldWire.ProgramCachePlan plan) {
            if (inventorySent && cachePlan == null) {
                inventorySent = false;
                cachePlan = new CachePlan(plan.ticket(), new ArrayDeque<>(plan.hashes()), new ArrayList<>());
            }
        } else if(envelope.message() instanceof WorldWire.Clear clear)remove(clear.scope(),"clear");
        else if(envelope.message() instanceof WorldWire.Stop stop)remove(stop.instance(),"stop");
        else if(envelope.message() instanceof WorldWire.ForgetProgram forget)forget(forget);
        else if(envelope.message() instanceof WorldWire.Lease lease) {
            for(UUID id:lease.scopes()){var scope=scopes.get(id);if(scope!=null)scope.deadline=now()+lease.timeoutMillis();
                else send(new WorldWire.Request(id));}
        } else if(envelope.message() instanceof WorldWire.Clock clock)sourceClock.confirm(clock.tickMillis(),now());
    }

    static double blockAnimationTime() { return sourceClock.presentation(now()); }

    private static void applyCachedPrograms() {
        var plan = cachePlan;
        if (plan == null) return;
        long start = System.nanoTime();
        for (int i = 0; i < 8 && !plan.pending().isEmpty(); i++) {
            if (i > 0 && System.nanoTime() - start >= 2_000_000L) break;
            String hash = plan.pending().removeFirst();
            var cached = programCache.get(hash);
            if (cached == null) continue;
            try {
                define(cached.program(), hash, cached.wireSize(), true);
                plan.installed().add(hash);
            } catch (RuntimeException | LinkageError unavailable) {
                // Missing or incompatible entries can be prepared again from the server.
            }
        }
        if (plan.pending().isEmpty()) {
            send(new WorldWire.ProgramCacheAck(plan.ticket(), plan.installed()));
            if (Boolean.getBoolean("expertbridge.lab"))
                System.out.println("BRIDGE_WORLD_PROGRAM_CACHE installed=" + plan.installed().size());
            cachePlan = null;
        }
    }

    private static void define(Program program,String hash,int bytes,boolean cached) {
        var previous=programs.get(program.id());
        if(previous!=null) {
            if (previous.hash().equals(hash)) {
                if (!cached && previous.cached())
                    programs.put(program.id(), new Definition(hash, previous.bytes(), previous.compiled(), false));
                return;
            }
            if (cached || !previous.cached() || scopes.values().stream().anyMatch(scope ->
                    scope.state != null && scope.state.program().equals(program.id())))
                throw new IllegalArgumentException("Immutable program hash conflict");
        }
        int previousBytes = previous == null ? 0 : previous.bytes();
        if ((previous == null && programs.size() >= 256) || programBytes - previousBytes + bytes > 32*1024*1024)
            throw new IllegalArgumentException("Program cache budget");
        var compiled=WorldProgramRuntime.compile(level,program);
        programs.put(program.id(),new Definition(hash,bytes,compiled,cached));programBytes+=bytes-previousBytes;
        WorldTrace.program(program.id(), hash, "PREPARE", programs.size(), programBytes);
    }

    private static void forget(WorldWire.ForgetProgram forget) {
        if (cachePlan != null) {
            cachePlan.pending().remove(forget.hash());
            cachePlan.installed().remove(forget.hash());
        }
        var current = programs.get(forget.program());
        if (current == null || !current.hash().equals(forget.hash())) return;
        if (scopes.values().stream().anyMatch(scope ->
                scope.state != null && scope.state.program().equals(forget.program()))) return;
        programs.remove(forget.program());
        programBytes -= current.bytes();
        WorldTrace.program(forget.program(), forget.hash(), "RETIRE", programs.size(), programBytes);
    }
    private static void frame(Frame frame) {
        dimension(frame.dimension());identity(frame.scope(),frame.generation());
        var old=scopes.get(frame.scope());
        if(old!=null&&old.state!=null)throw new IllegalArgumentException("Scope kind conflict");
        if(old!=null&&old.generation==frame.generation()&&(frame.tick()<old.frameTick||frame.tick()==old.frameTick&&!frame.replace()))
            throw new IllegalArgumentException("Outdated frame tick");
        var particles=new ArrayList<ClientboundLevelParticlesPacket>();int physical=0;
        for(var particle:frame.particles()) {
            var decoded=NativeWorldPackets.particle(level,particle);physical+=Math.max(1,decoded.getCount());particles.add(decoded);
        }
        if(physical>65536)throw new IllegalArgumentException("Frame particle work budget");
        var templates=new ArrayList<NativeWorldPackets.Template>(frame.displays().size());
        Map<DisplayTemplate,NativeWorldPackets.Template> blockTemplates=null;
        for(var display:frame.displays()) {
            var template=display.template();
            if(template.kind()==DisplayKind.CUSTOM_BLOCK) {
                if(blockTemplates==null)blockTemplates=new IdentityHashMap<>();
                templates.add(blockTemplates.computeIfAbsent(template, value->NativeWorldPackets.template(level,value)));
            } else templates.add(NativeWorldPackets.template(level,template));
        }
        var ids=new HashSet<UUID>();
        if(old!=null&&old.generation==frame.generation()&&!frame.replace())ids.addAll(old.nodes.keySet());
        ids.removeAll(frame.removals());for(var display:frame.displays())ids.add(display.id());
        var sizes=new HashMap<UUID,Integer>();
        if(old!=null&&old.generation==frame.generation()&&!frame.replace())
            old.nodes.forEach((id,node)->sizes.put(id,node.template.encodedBytes()));
        for(UUID id:frame.removals())sizes.remove(id);
        for(int i=0;i<frame.displays().size();i++)sizes.put(frame.displays().get(i).id(),templates.get(i).encodedBytes());
        long snapshotBytes=57L+frame.dimension().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        for(int bytes:sizes.values())snapshotBytes+=70L+bytes;
        if(snapshotBytes>WorldVisuals.MAX_FRAME_BYTES)throw new IllegalArgumentException("World snapshot recovery budget");
        capacity(frame.scope(),ids.size(),0);
        try {
        Scope scope=old==null?new Scope(frame.scope()):old;
        if(scope.generation!=frame.generation()||frame.replace()) {
            for(var entry:List.copyOf(scope.nodes.entrySet()))if(!ids.contains(entry.getKey()))removeNode(scope,entry.getKey(),"replace");
            if(scope.generation!=frame.generation())removeNodes(scope,"generation");
        }
        scope.generation=frame.generation();scope.frameTick=frame.tick();scope.deadline=now()+frame.leaseMillis();
        scopes.put(frame.scope(),scope);rememberGeneration(frame.scope(),frame.generation());
        for(UUID id:frame.removals())removeNode(scope,id,"remove");
        for(int i=0;i<frame.displays().size();i++) {
            var snapshot=frame.displays().get(i);var template=templates.get(i);
            var position=new Vec3(snapshot.position().x(),snapshot.position().y(),snapshot.position().z());
            var node=node(scope,snapshot.id(),template,position,snapshot.yaw(),snapshot.pitch());
            NativeWorldPackets.position(node.entity,position,snapshot.yaw(),snapshot.pitch(),snapshot.interpolate(),false);
            node.requested=position;
            node.requestedYaw=snapshot.yaw();node.requestedPitch=snapshot.pitch();
            WorldTrace.display(level,scope.id,frame.tick(),i,"FRAME",snapshot.id(),node.entity,template,"UPSERT",node.requested,node.requestedYaw,node.requestedPitch);
        }
        // Projection still checks the exact local carrier before drawing or masking it.
        scope.residentBlocks = frame.particles().isEmpty() && !scope.nodes.isEmpty() && scope.nodes.values().stream()
                .allMatch(node -> node.entity instanceof ClientBlockModels.Projection);
        scope.confirmationDeadline = 0;
        for(int i=0;i<particles.size();i++) {
            var packet=particles.get(i);NativeWorldPackets.emit(packet);WorldTrace.particle(level,scope.id,frame.tick(),i,"FRAME",packet);
            emitted(scope,packet);
        }
        acceptedFrames++;
        } catch(RuntimeException|LinkageError failed) {throw new CommitFailure(frame,failed);}
    }
    private static void state(State state,long ticket) {
        dimension(state.dimension());identity(state.instance(),state.generation());
        var definition=programs.get(state.program());if(definition==null)throw new IllegalArgumentException("Program not prepared");
        var scope=scopes.get(state.instance());
        if(scope!=null&&scope.state==null)throw new IllegalArgumentException("Scope kind conflict");
        if(scope!=null&&scope.generation==state.generation()&&ticket<=scope.lastTicket)
            throw new IllegalArgumentException("Outdated program state ticket");
        capacity(state.instance(),definition.compiled().displayCost(),definition.compiled().work());
        if(scope==null)scope=new Scope(state.instance());
        if(scope.generation!=state.generation()||scope.state!=null&&!scope.state.program().equals(state.program())) {
            removeNodes(scope,"program generation");scope.samples.clear();
            scope.displayIds = new UUID[definition.compiled().displayCost()];
        }
        scope.generation=state.generation();scope.state=state;scope.deadline=now()+state.leaseMillis();
        scope.sampledMillis=now();scope.sampledTicks=sourceClock.confirmed();scope.lastTicket=ticket;
        scopes.put(scope.id,scope);rememberGeneration(scope.id,scope.generation);
        acceptedStates++;
    }

    /** Run before vanilla entity ticks, preserving native two-tick display interpolation. */
    public static void beforeTick() {
        if(!ClientBridge.active()||level==null||level!=Minecraft.getInstance().level)return;
        long now = now();
        double presentation = sourceClock.presentation(now);
        for(var scope:List.copyOf(scopes.values()))if(scope.state!=null) {
            var state=scope.state;var definition=programs.get(state.program());if(definition==null)continue;
            try {
                VisualPose anchor;
                var q=state.rotation();var rotation=new Quaternionf(q.x(),q.y(),q.z(),q.w());
                if(state.attachment()!=null) {
                    var attached=ClientVisuals.programAttachment(state.attachment());
                    if(attached==null){removeNodes(scope,"entity unavailable");scope.samples.clear();continue;}
                    anchor=new VisualPose(attached.position(),new Quaternionf(attached.rotation()).mul(rotation),attached.scale());
                } else anchor=new VisualPose(new Vec3(state.anchor().x(),state.anchor().y(),state.anchor().z()),rotation,new Vector3f(1));
                double delta=state.clock()==Clock.REALTIME?now-scope.sampledMillis:presentation-scope.sampledTicks;
                double seconds=(state.elapsedMillis()+Math.max(0,delta)*state.rate())/1000.0;
                long cadence=state.clock()==Clock.SERVER_TICKS?(long)(presentation/50):now/50;
                var expansion=WorldProgramRuntime.expand(definition.compiled(),state,seconds,cadence,anchor,scope.samples,scope.displayIds);
                var alive=new HashSet<UUID>();for(var draw:expansion.displays())alive.add(draw.id());
                for(var entry:List.copyOf(scope.nodes.entrySet()))
                    if(expansion.sampled().contains(entry.getValue().emitter)&&!alive.contains(entry.getKey()))removeNode(scope,entry.getKey(),"disabled");
                for(var draw:expansion.displays()) {
                    var node=node(scope,draw.id(),draw.template(),draw.position(),0,0);node.emitter=draw.emitter();
                    NativeWorldPackets.position(node.entity,draw.position(),0,0,true,false);
                    node.requested=draw.position();node.requestedYaw=node.requestedPitch=0;
                    WorldProgramRuntime.transform((Display)node.entity,draw.transform());
                    WorldTrace.display(level,scope.id,cadence,draw.point(),"PROGRAM",draw.id(),node.entity,draw.template(),"UPSERT",node.requested,0,0);
                }
                for(var emission:expansion.particles()) {
                    NativeWorldPackets.emit(emission.packet());WorldTrace.particle(level,scope.id,cadence,emission.index(),"PROGRAM",emission.packet());
                    emitted(scope,emission.packet());
                }
                scope.lastProgramTick=cadence;
                for(int emitter:expansion.sampled())scope.samples.put(emitter,cadence);
            } catch(RuntimeException|LinkageError invalid) {
                runtimeFaults++;
                remove(scope.id,"program failure");send(new WorldWire.Fault(scope.id,scope.generation,reason(invalid)));
            }
        }
    }

    private static Node node(Scope scope,UUID id,NativeWorldPackets.Template template,Vec3 at,float yaw,float pitch) {
        var node=scope.nodes.get(id);
        if(node!=null&&node.template.kind()!=template.kind()){removeNode(scope,id,"kind");node=null;}
        if(node==null) {
            UUID nativeLogical=UUID.nameUUIDFromBytes((scope.id+"/"+id).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            node=new Node(NativeWorldPackets.add(level,nativeLogical,epoch,template,at,yaw,pitch),template);
            scope.nodes.put(id,node);
        } else if (node.template != template) {
            // A compiled program reuses palette entries. Its calculated pose is applied separately.
            NativeWorldPackets.metadata(node.entity,template);
            node.template=template;
        }
        return node;
    }
    private static void capacity(UUID excluding,int displays,int work) {
        if(!scopes.containsKey(excluding)&&scopes.size()>=256)throw new IllegalArgumentException("World scope budget");
        for(var scope:scopes.values())if(!scope.id.equals(excluding)) {
            if(scope.state==null)displays+=scope.nodes.size();
            else {var d=programs.get(scope.state.program()).compiled();displays+=d.displayCost();work+=d.work();}
        }
        if(displays>4096||work>8_000_000)throw new IllegalArgumentException("World renderer budget");
    }
    private static void identity(UUID id,long generation) {
        if(generations.getOrDefault(id,0L)>generation)throw new IllegalArgumentException("Old world generation");
    }
    public static Map<String,Long> diagnostics() {
        int displays=0,states=0;for(var scope:scopes.values()){displays+=scope.nodes.size();if(scope.state!=null)states++;}
        return Map.ofEntries(Map.entry("epoch",epoch),Map.entry("programs",(long)programs.size()),Map.entry("programBytes",(long)programBytes),
                Map.entry("programCacheBytes", (long) programCache.bytes()),
                Map.entry("scopes",(long)scopes.size()),Map.entry("states",(long)states),Map.entry("displays",(long)displays),Map.entry("sourceMillis",sourceClock.confirmed()),
                Map.entry("acceptedFrames",acceptedFrames),Map.entry("acceptedStates",acceptedStates),Map.entry("particleEvents",particleEvents),
                Map.entry("customBlocks",(long)ClientBlockModels.visible()),Map.entry("customBlockDetails",(long)ClientBlockModels.detailed()),
                Map.entry("suppressedCarriers",ClientBlockModels.suppressed()),
                Map.entry("maskedBlocks",(long)ClientBlockModels.masked()),
                Map.entry("requestedParticles",requestedParticles),Map.entry("rejectedTransfers",rejectedTransfers),Map.entry("runtimeFaults",runtimeFaults));
    }
    public static List<Map<String,Object>> snapshots() {
        var snapshots=new ArrayList<Map<String,Object>>();
        for(var scope:scopes.values()) {
            var row=new LinkedHashMap<String,Object>();row.put("scope",scope.id.toString());row.put("generation",scope.generation);
            row.put("frameTick",scope.frameTick);row.put("deadline",scope.deadline);row.put("sourceMillis",sourceClock.confirmed());
            row.put("particleEvents",scope.particleEvents);row.put("requestedParticles",scope.requestedParticles);row.put("lastProgramTick",scope.lastProgramTick);
            if(scope.state!=null) {
                row.put("program",scope.state.program().value());row.put("state",scope.state);
                row.put("sampledMillis",scope.sampledMillis);row.put("sampledTicks",scope.sampledTicks);
            }
            var nodes=new ArrayList<Map<String,Object>>();
            for(var entry:scope.nodes.entrySet()) {
                var node=entry.getValue();var n=new LinkedHashMap<String,Object>();n.put("logicalId",entry.getKey().toString());
                n.put("entityId",node.entity.getId());n.put("uuid",node.entity.getUUID().toString());n.put("kind",node.template.kind().name());
                n.put("nativeType",net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(node.entity.getType()).toString());
                n.put("pickable",node.entity.isPickable());n.put("noPhysics",node.entity.noPhysics);n.put("ageTicks",node.entity.tickCount);
                n.put("inWater",node.entity.isInWater());n.put("implicitParticleEvents",NativeWorldPackets.implicitParticles(node.entity));
                n.put("position",List.of(node.entity.getX(),node.entity.getY(),node.entity.getZ()));
                n.put("requestedPosition",List.of(node.requested.x,node.requested.y,node.requested.z));
                n.put("requestedYaw",node.requestedYaw);n.put("requestedPitch",node.requestedPitch);
                if(node.entity instanceof ImprintDisplay imprint) {
                    var skin=imprint.skin();
                    n.put("owner",imprint.clip.skin().owner().toString());n.put("model",skin.model().name());
                    n.put("skin",skin.body().texturePath().toString());n.put("skinParts",imprint.clip.skin().parts());
                    n.put("phase",imprint.clip.phase());n.put("submittedCopies",imprint.submittedCopies);n.put("renderSubmissions",imprint.submissions);
                    n.put("tintMaterial",imprint.pigmentSubmitted);n.put("timeSection",imprint.sectionSubmitted);
                    n.put("shaderPack",ShaderPackPipeline.active());
                } else n.put("metadata",Base64.getEncoder().encodeToString(NativeWorldPackets.witness(level,node.entity,node.template)));
                nodes.add(n);
            }
            row.put("nodes",nodes);snapshots.add(row);
        }
        return List.copyOf(snapshots);
    }
    private static void rememberGeneration(UUID id,long generation) {
        generations.put(id,generation);
        while(generations.size()>4096)generations.remove(generations.keySet().iterator().next());
    }
    private static void emitted(Scope scope,ClientboundLevelParticlesPacket packet) {
        scope.particleEvents++;particleEvents++;
        int requested=Math.max(1,packet.getCount());scope.requestedParticles+=requested;requestedParticles+=requested;
    }
    private static void dimension(String dimension) {
        if(!level.dimension().identifier().toString().equals(dimension))throw new IllegalArgumentException("World dimension mismatch");
    }
    private static void remove(UUID id,String reason) {
        var scope=scopes.remove(id);if(scope!=null)removeNodes(scope,reason);
    }
    private static void removeNodes(Scope scope,String reason) {
        for(UUID id:List.copyOf(scope.nodes.keySet()))removeNode(scope,id,reason);
    }
    private static void removeNode(Scope scope,UUID id,String reason) {
        var node=scope.nodes.remove(id);
        if(node==null)return;
        if(node.entity instanceof ClientBlockModels.Projection block)ClientBlockModels.remove(block);
        node.entity.discard();WorldTrace.removed(scope.id,id,reason);
    }
    private static void feedback(long ticket,ActionId program,String hash,boolean accepted,String reason) {
        send(new WorldWire.Feedback(ticket,program,hash,accepted,reason));
    }
    private static void send(WorldWire.Message message) {
        ClientBridge.send(new Wire.WorldData(WorldWire.encode(new WorldWire.Envelope(epoch,++sequence,now(),message))));
    }
    private static String reason(Throwable error) {
        String text=error.getMessage();return text==null?error.getClass().getSimpleName():text.substring(0,Math.min(128,text.length()));
    }
    private static long now(){return System.nanoTime()/1_000_000;}
}

package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.contact.*;
import dev.expertbridge.avatar.model.*;
import com.mojang.authlib.GameProfile;
import java.util.*;
import java.lang.reflect.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.commons.*;

/** Offline adapter of compiled production methods. Native world/skin/contact endpoints are inert;
 * actual registry wire decoding, extraction/stance logic, runtime body composition, imported rig
 * and frozen skin mesh generation execute unchanged. No Minecraft startup/network/render thread. */
public final class AvatarStanceMappedFixture {
 public static final class WorldKey {public String identifier(){return "test:world";}}
 public static class World {public Map<Integer,Entity> actors=new HashMap<>();public WorldKey dimension(){return new WorldKey();}public Entity getEntity(int id){return actors.get(id);}public long getGameTime(){return 40;}}
 public enum Pose {FALL_FLYING}
 public static class Entity {
  public UUID id=UUID.randomUUID();public World world;public int entityId=3,tickCount=40;public double xOld=0,yOld=60,zOld=0;
  public float yBodyRotO,yBodyRot;public boolean removed,spectator,alive=true,sleeping,flying,swimming=true,water,passenger;
  public UUID getUUID(){return id;}public int getId(){return entityId;}public World level(){return world;}public boolean isRemoved(){return removed;}public boolean isSpectator(){return spectator;}
  public boolean isAlive(){return alive;}public boolean isSleeping(){return sleeping;}public boolean isFallFlying(){return flying;}public boolean hasPose(Pose p){return flying;}public boolean isVisuallySwimming(){return swimming;}public boolean isInWater(){return water;}public boolean isPassenger(){return passenger;}
  public double getX(){return xOld;}public double getY(){return yOld;}public double getZ(){return zOld;}public float getYHeadRot(){return 0;}public net.minecraft.world.phys.Vec3 getDeltaMovement(){return net.minecraft.world.phys.Vec3.ZERO;}
  public GameProfile getGameProfile(){return new GameProfile(id,"Fixture");}
 }
 public static class Info {public GameProfile getProfile(){return null;}}
 public static class Connection {public Info getPlayerInfoIgnoreCase(String s){return null;}}
 public static class Minecraft {public static Minecraft instance;public World level;public Entity player;public static Minecraft getInstance(){return instance;}public Connection getConnection(){return null;}}
 public static class LivingState {public double x,y,z;public float bodyRot,scale=1;public int lightCoords=15728880;public boolean isInvisible;}
 public static class State extends LivingState {public Object skin=new Object();public boolean isSpectator,isCrouching,showHat=true,showJacket=true;}
 public static class Preview extends State {}
 public static class Bridge {public static boolean connected=true;public static long epoch=1;public static final List<Wire.Packet> sent=new ArrayList<>();public static boolean active(){return connected;}public static long epoch(){return epoch;}public static void send(Wire.Packet p){sent.add(p);}}
 public static class NativeAppearance {public static boolean preparing;public static boolean preparing(){return preparing;}public static Avatars.Profile previewProfile(LivingState s){return null;}public static void reset(){}public static void extract(Entity e,State s,float p,Avatars.Profile profile){}}
 public static class FreeTouchInput {public static void applied(UUID token,long revision){throw new AssertionError("Unexpected touch ACK");}}
 public static class ContactInput {public static void reset(){}public static void tick(){}}
 public static class Peer {public static void reset(){}public static void tick(){}public static Result apply(Entity e,State s,float p,Map<String,Double> c,Map<String,BoneTransform> pose,ClientAvatarRoot.Root root){return null;}public record Result(ClientAvatarRoot.Root root,Map<String,BoneTransform> pose){}}
 public static class ArmStyle {public static boolean slim(Avatars.Profile p,Object skin){return AvatarArmStyle.slim(p,false);}}
 public static class Ordinary {public static Map<String,BoneTransform> capture(Entity e,State s){throw new AssertionError("Unexpected ordinary-pose route");}}
 public static class FrozenFrame {
  public static Runnable evaluationHook=()->{};
  public final ImportedHumanoidProfile.BodyFrame body;public final AvatarForegroundTransform transform;public final boolean storedNormalLighting;
  public FrozenFrame(ImportedHumanoidProfile.BodyFrame body,State s,int light,long generation,int budget,AvatarForegroundTransform transform){this(body,s,light,generation,budget,transform,false);}
  public FrozenFrame(ImportedHumanoidProfile.BodyFrame body,State s,int light,long generation,int budget,AvatarForegroundTransform transform,boolean storedNormalLighting){evaluationHook.run();this.body=body;this.transform=transform;this.storedNormalLighting=storedNormalLighting;}
  public static int sourceOverlay(){return 10<<16;}public AvatarForegroundTransform transform(){return transform;}
 }
 /** A deterministic already-decoded animation sampling endpoint. Extraction itself is production. */
 public static class Live {public Entity entity;public ClientAnimations.Sample value;public Animations.Layer layer;public int calls;public ClientAnimations.Sample sample(long n){calls++;return value;}}
 public static class Sampling {
  public static Class<?> extraction;
  public static boolean initialCurrent;public static List<ClientAnimations.Sample> initialSamples;
  public static boolean initialAvatarSourceCurrent(UUID actor,ActorControl.Reference reference){return initialCurrent;}
  public static List<ClientAnimations.Sample> initialAvatarSamples(UUID actor,ActorControl.Reference reference,Avatars.Placement placement){return initialCurrent?initialSamples:null;}
  @SuppressWarnings("unchecked") public static List<ClientAnimations.Sample> samples(LivingState s){try{return (List<ClientAnimations.Sample>)extraction.getMethod("samples",LivingState.class).invoke(null,s);}catch(Exception e){throw new AssertionError(e);}}
  public static AvatarScalarAdapter.Pose avatarPose(List<ClientAnimations.Sample> s){return ClientAnimations.avatarPose(s);}
  public static void beginEvaluationCycle(){ClientAnimations.beginEvaluationCycle();}
 }
 public final Class<?> registry,runtime,extraction;public final Minecraft mc;public final Entity actor;public final State state=new State();public final Live live=new Live();
 public AvatarStanceMappedFixture()throws Exception{
  Bridge.connected=true;Bridge.epoch=1;Bridge.sent.clear();NativeAppearance.preparing=false;
  mc=new Minecraft();mc.level=new World();actor=new Entity();actor.world=mc.level;mc.level.actors.put(actor.entityId,actor);Minecraft.instance=mc;
  var loader=new FixtureLoader();registry=loader.loadClass("dev.expertbridge.client.OfflineStanceRegistry");runtime=loader.loadClass("dev.expertbridge.client.OfflineStanceRuntime");extraction=loader.loadExtraction();Sampling.extraction=extraction;
  Sampling.initialCurrent=false;Sampling.initialSamples=null;FrozenFrame.evaluationHook=()->{};invoke(registry,"reset",new Class[]{});invoke(runtime,"beginFrame",new Class[]{});
  field(extraction,"level").set(null,mc.level);
  live.entity=actor;live.layer=new Animations.Layer("authored",0,Animations.Blend.REPLACE_REST,1,Map.of(),0,0);
  byte[] bytes;
  try(var input=getClass().getResourceAsStream("/avatar/stance-waiting-help-01.bin")){if(input==null)throw new AssertionError("Source-derived waiting fixture absent");bytes=input.readAllBytes();}
  var decoded=AnimationWire.decodeClip(bytes);var channels=AnimationMath.sampleChannels(decoded,0);
  live.value=new ClientAnimations.Sample(UUID.randomUUID(),live.layer,1,Map.of(),channels.scalars(),channels.binary32());
  ((Map<Integer,List<Live>>)field(extraction,"byEntity").get(null)).put(actor.entityId,List.of(live));
 }
 public static Field field(Class<?> c,String n)throws Exception{var f=c.getDeclaredField(n);f.setAccessible(true);return f;}
 public static Object invoke(Class<?> c,String n,Class<?>[] t,Object...args)throws Exception{try{var m=c.getDeclaredMethod(n,t);m.setAccessible(true);return m.invoke(null,args);}catch(InvocationTargetException e){throw new AssertionError(n,e.getCause());}}
 public void receive(AvatarWire.Message m)throws Exception{invoke(registry,"receive",new Class[]{byte[].class},AvatarWire.encode(m));}
 public Avatars.Binding install(Avatars.Mode mode,boolean activation)throws Exception{return installWithFixtureLightingAdmission(mode,activation,false);}
 /** Explicit fake capability admission for offline extraction testing, NOT a renderer/handshake proof. */
 public Avatars.Binding installWithFixtureLightingAdmission(Avatars.Mode mode,boolean activation,boolean lighting)throws Exception{
  if(lighting)field(registry,"equipmentLightingEpoch").setLong(null,Bridge.epoch);
  var recipe=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D,Avatars.Parameter.REPLACEMENT_ACTIVATION,activation?1D:0D),Avatars.RootAnchor.CENTER,0,"",1);
  var profile=new Avatars.Profile("stance",mode,Set.of(),List.of(),recipe);if(lighting)profile=AvatarEquipmentLighting.select(profile,true);byte[] bytes=AvatarProfiles.encode(profile);String hash=AvatarProfiles.hash(bytes);
  receive(new AvatarWire.Asset(Bridge.epoch,hash,bytes.length,0,bytes));
  var binding=new Avatars.Binding(UUID.randomUUID(),actor.id,hash,1,new Avatars.Placement("test:world",0,0,0,0,.90234375f,true));
  receive(new AvatarWire.Bind(Bridge.epoch,binding,10000));return binding;
 }
 public void extract()throws Exception{invoke(extraction,"extract",new Class[]{Entity.class,LivingState.class},actor,state);}
 public FrozenFrame render()throws Exception{
  invoke(registry,"extract",new Class[]{Entity.class,LivingState.class},actor,state);
  invoke(runtime,"extract",new Class[]{Entity.class,State.class,float.class},actor,state,.5f);
  return (FrozenFrame)invoke(runtime,"frame",new Class[]{State.class},state);
 }
 public List<ClientAnimations.Sample> samples(){return Sampling.samples(state);}
 public Object eligibility()throws Exception{return invoke(registry,"foreground",new Class[]{Entity.class},actor);}
 public void expire(Avatars.Binding b)throws Exception{
  var values=(Map<UUID,Object>)field(registry,"bindings").get(null);Object old=values.get(b.token());var constructor=old.getClass().getDeclaredConstructor(Avatars.Binding.class,long.class);constructor.setAccessible(true);values.put(b.token(),constructor.newInstance(b,0L));
 }
 public void replaceBinding(Avatars.Binding b)throws Exception{
  var values=(Map<UUID,Object>)field(registry,"bindings").get(null);Object old=values.values().iterator().next();var constructor=old.getClass().getDeclaredConstructor(Avatars.Binding.class,long.class);constructor.setAccessible(true);values.clear();values.put(b.token(),constructor.newInstance(b,Long.MAX_VALUE));
 }
 public void clearAssets()throws Exception{((AvatarAssetCache<?>)field(registry,"assets").get(null)).clear();}
 private static String name(Class<?> c){return c.getName().replace('.','/');}
 static ClassNode read(String n)throws Exception{try(var in=AvatarStanceMappedFixture.class.getClassLoader().getResourceAsStream(n+".class")){if(in==null)throw new AssertionError(n);var node=new ClassNode();new ClassReader(in).accept(node,0);return node;}}
 static final class FixtureLoader extends ClassLoader {
  final Map<String,String> map=new HashMap<>();final Map<String,String> originals=new HashMap<>();
  FixtureLoader(){super(AvatarStanceMappedFixture.class.getClassLoader());
   map.put("dev/expertbridge/client/StoppedTokenFence","dev/expertbridge/client/OfflineStanceStoppedTokenFence");originals.put("dev.expertbridge.client.OfflineStanceStoppedTokenFence","dev/expertbridge/client/StoppedTokenFence");
   for(String root:List.of("ClientAvatars","ClientAvatarRuntime","ClientAvatarDynamics","AvatarHairMotion")){
    String dest=switch(root){case "ClientAvatars"->"OfflineStanceRegistry";case "ClientAvatarRuntime"->"OfflineStanceRuntime";default->"OfflineStance"+root;};
    for(String suffix:List.of("","$InitialGate","$InitialFrame","$Asset","$Live","$Pending","$PreviewKey","$ActorIdentity","$Foreground","$Cached","$ActorState","$PreviewInput","$RotationDelta","$State")){
     String original="dev/expertbridge/client/"+root+suffix,target="dev/expertbridge/client/"+dest+suffix;map.put(original,target);originals.put(target.replace('/','.'),original);
    }
   }
   map.put("net/minecraft/world/entity/Entity",name(Entity.class));map.put("net/minecraft/world/entity/LivingEntity",name(Entity.class));map.put("net/minecraft/client/player/LocalPlayer",name(Entity.class));map.put("net/minecraft/world/level/Level",name(World.class));map.put("net/minecraft/client/multiplayer/ClientLevel",name(World.class));map.put("net/minecraft/resources/ResourceKey",name(WorldKey.class));map.put("net/minecraft/resources/Identifier","java/lang/String");
   map.put("net/minecraft/client/Minecraft",name(Minecraft.class));map.put("net/minecraft/client/multiplayer/ClientPacketListener",name(Connection.class));map.put("net/minecraft/client/multiplayer/PlayerInfo",name(Info.class));map.put("net/minecraft/world/entity/Pose",name(Pose.class));
   map.put("net/minecraft/client/renderer/entity/state/LivingEntityRenderState",name(LivingState.class));map.put("net/minecraft/client/renderer/entity/state/AvatarRenderState",name(State.class));map.put("net/minecraft/world/entity/player/PlayerSkin","java/lang/Object");map.put("dev/expertbridge/client/PreviewAvatarState",name(Preview.class));
   map.put("dev/expertbridge/client/ClientBridge",name(Bridge.class));map.put("dev/expertbridge/client/ClientNativeAppearance",name(NativeAppearance.class));map.put("dev/expertbridge/client/ClientAvatarContactInput",name(ContactInput.class));map.put("dev/expertbridge/client/ClientAvatarPeerControl",name(Peer.class));map.put("dev/expertbridge/client/ClientAvatarPeerControl$Result",name(Peer.Result.class));map.put("dev/expertbridge/client/ClientAvatarArmStyle",name(ArmStyle.class));map.put("dev/expertbridge/client/ClientAvatarOrdinaryPose",name(Ordinary.class));map.put("dev/expertbridge/client/ClientDeformableAvatarFrame",name(FrozenFrame.class));map.put("dev/expertbridge/client/ClientAnimations",name(Sampling.class));map.put("dev/expertbridge/client/ClientAvatarFreeTouchInput",name(FreeTouchInput.class));
  }
  @Override protected Class<?> findClass(String n)throws ClassNotFoundException{String original=originals.get(n);if(original==null)throw new ClassNotFoundException(n);try{return define(read(original),map);}catch(Exception e){throw new ClassNotFoundException(n,e);}}
  Class<?> define(ClassNode node,Map<String,String> mapping){var writer=new ClassWriter(0);node.accept(new ClassRemapper(writer,new SimpleRemapper(mapping)));var bytes=writer.toByteArray();return defineClass(null,bytes,0,bytes.length);}
  Class<?> loadExtraction()throws Exception{
   var node=read("dev/expertbridge/client/ClientAnimations");node.name="dev/expertbridge/client/OfflineStanceExtraction";node.nestMembers=null;node.innerClasses.clear();node.fields.clear();node.methods.removeIf(m->!Set.of("extract","stance","entitySamples","samples","firstPersonSamples").contains(m.name)&&!m.name.startsWith("lambda$extract$")&&!m.name.startsWith("lambda$entitySamples$"));
   var fields=Map.of("renderState","Ljava/util/Map;","byEntity","Ljava/util/Map;","level", "Lnet/minecraft/client/multiplayer/ClientLevel;","LAB","Z","lastLabStance","Ljava/lang/String;","samplingNanos","J","sampledTargets","I");
   fields.forEach((n,d)->node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC,n,d,null,null)));
   var now=new MethodNode(Opcodes.ACC_STATIC,"now","()J",null,null);now.instructions.add(new InsnNode(Opcodes.LCONST_0));now.instructions.add(new InsnNode(Opcodes.LRETURN));now.maxStack=2;node.methods.add(now);
   var mappings=new HashMap<>(map);mappings.put("dev/expertbridge/client/ClientAnimations",node.name);mappings.put("dev/expertbridge/client/ClientAnimations$Live",name(Live.class));
   for(var m:node.methods){m.access=(m.access&~Opcodes.ACC_PRIVATE)|Opcodes.ACC_PUBLIC;}
   Class<?> result=define(node,mappings);field(result,"renderState").set(null,new WeakHashMap<>());field(result,"byEntity").set(null,new HashMap<>());return result;
  }
 }
}

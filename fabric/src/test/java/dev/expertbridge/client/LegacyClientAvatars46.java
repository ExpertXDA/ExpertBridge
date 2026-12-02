package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.core.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import java.io.ByteArrayOutputStream;
import java.util.*;
/** Client-owned bounded profile/lease registry. Unsupported full replacements never hide vanilla. */
public final class LegacyClientAvatars46 {
 public static final Avatars.Support SUPPORT=new Avatars.Support(Avatars.VERSION,Set.of(Avatars.Capability.STATIC_QUADS,Avatars.Capability.ACTOR_SKIN_CUTOUT,Avatars.Capability.NATIVE_BONE_ANCHORS,Avatars.Capability.CONTINUOUS_LIMBS,Avatars.Capability.SHAPED_TORSO,Avatars.Capability.SKIN_HAIR_PHYSICS,Avatars.Capability.CONTACT_DEFORMATION,Avatars.Capability.LOCAL_SURFACE_PICKING,Avatars.Capability.EQUIPMENT_FIT,Avatars.Capability.FIRST_PERSON,Avatars.Capability.FULL_REPLACEMENT,Avatars.Capability.ATTACHED_TEXT,Avatars.Capability.NATIVE_APPEARANCE));
 private record Asset(Avatars.Profile profile,int bytes){}
 private record Live(Avatars.Binding binding,long expires){}
 private static final class Pending {final int total;final long born=now();final ByteArrayOutputStream data=new ByteArrayOutputStream();Pending(int total){this.total=total;}}
 private static final AvatarAssetCache<Asset> assets=new AvatarAssetCache<>(128,32*1024*1024);
 private record PreviewKey(UUID session,String node){}
 private static final Map<PreviewKey,String> previewPins=new HashMap<>();private static final Map<String,Long> preparePins=new HashMap<>();private static final Map<String,Pending> pending=new HashMap<>();
 private static final Map<UUID,Live> bindings=new HashMap<>();private static final Map<UUID,Long> stopped=new HashMap<>();
 private static final Set<UUID> touchTargets=new HashSet<>(),retiredTouchTargets=new HashSet<>();private static long visualFenceEpoch=Long.MIN_VALUE;
 private record ActorIdentity(UUID entity,String localName,UUID localProfile) {
  boolean matches(UUID target){return localName==null?entity.equals(target):PlayerVisualIdentity.matchesLocal(entity,localName,localProfile,target);}
 }
 private static final Map<LivingEntityRenderState,ActorIdentity> actors=new WeakHashMap<>();
 private LegacyClientAvatars46(){}
 private static long now(){return System.nanoTime()/1_000_000;}
 public static void reset(){ClientAvatarPeerControl.reset();ClientAvatarContactInput.reset();assets.clear();pending.clear();bindings.clear();stopped.clear();if(visualFenceEpoch!=ClientBridge.epoch()){touchTargets.clear();retiredTouchTargets.clear();visualFenceEpoch=ClientBridge.epoch();}else retiredTouchTargets.addAll(touchTargets);actors.clear();previewPins.clear();preparePins.clear();ClientAvatarRuntime.reset();ClientNativeAppearance.reset();}
 private static ActorIdentity identity(LivingEntity entity){
  var client=net.minecraft.client.Minecraft.getInstance();String name=null;UUID profile=null;
  if(entity==client.player){name=client.player.getGameProfile().name();var connection=client.getConnection();var info=connection==null?null:connection.getPlayerInfoIgnoreCase(name);if(info!=null)profile=info.getProfile().id();}
  return new ActorIdentity(entity.getUUID(),name,profile);
 }
 public static void extract(LivingEntity entity,LivingEntityRenderState state){actors.put(state,identity(entity));}
 public static boolean isLocalActor(LivingEntityRenderState state){ActorIdentity actor=actors.get(state);return actor!=null&&actor.localName()!=null;}
 public static Avatars.Profile profile(String hash){Asset a=assets.get(hash);return a==null?null:a.profile;}
 public static Avatars.Profile profile(LivingEntityRenderState state){var preview=ClientNativeAppearance.previewProfile(state);if(preview!=null)return preview;var binding=binding(state);Asset a=binding==null?null:assets.get(binding.profileHash());return a==null?null:ClientAvatarFreeTouchRender.effective(binding.token(),a.profile);}
 public static Avatars.Profile profile(UUID actor){Live selected=select(id->matchesActor(actor,id));Asset a=selected==null?null:assets.get(selected.binding.profileHash());return a==null?null:ClientAvatarFreeTouchRender.effective(selected.binding.token(),a.profile);}
 /** Resolve local online/offline identity even before the first world render-state extraction. */
 public static Avatars.Profile profile(LivingEntity actor){Live selected=select(identity(actor)::matches);Asset a=selected==null?null:assets.get(selected.binding.profileHash());return a==null?null:ClientAvatarFreeTouchRender.effective(selected.binding.token(),a.profile);}
 /** Current imported foreground ownership shared by extraction and replacement rendering.
  * Entity-based because superclass extraction precedes render-state identity/skin population.
  * Cached assets passed hash/schema/capability validation; reset fences them at every epoch. */
 record Foreground(Avatars.Binding binding,Avatars.Profile profile){}
 static Foreground foreground(LivingEntity actor){
  var client=net.minecraft.client.Minecraft.getInstance();
  if(!ClientBridge.active()||visualFenceEpoch!=ClientBridge.epoch()||ClientNativeAppearance.preparing()
    ||client.level==null||actor.level()!=client.level||actor.isRemoved()||actor.isSpectator()
    ||client.level.getEntity(actor.getId())!=actor)return null;
  Live selected=select(identity(actor)::matches);if(selected==null)return null;
  var binding=selected.binding;Asset asset=assets.get(binding.profileHash());
  if(asset==null||asset.profile.mode()!=Avatars.Mode.REPLACE||asset.profile.humanoid()==null
    ||binding.placement()==null||!binding.placement().dimension().equals(client.level.dimension().identifier().toString()))return null;
  return new Foreground(binding,ClientAvatarFreeTouchRender.effective(binding.token(),asset.profile));
 }

 private static boolean nativeLane(String hash){Asset a=assets.get(hash);return a!=null&&a.profile.mode()==Avatars.Mode.NATIVE_APPEARANCE;}
 private static Live select(java.util.function.Predicate<UUID> match){return select(match,true);}
 private static Live select(java.util.function.Predicate<UUID> match,boolean visual){Live selected=null;long time=now();for(Live live:bindings.values())if(live.expires>time&&match.test(live.binding.actor())&&(!visual||foreground(live.binding))&&(selected==null||nativeLane(selected.binding.profileHash())&&!nativeLane(live.binding.profileHash())))selected=live;return selected;}
 /** Raw installed bindings remain visible to Ready/grant validation before visual activation. */
 private static boolean foreground(Avatars.Binding binding){Asset asset=assets.get(binding.profileHash());if(asset==null)return false;var recipe=asset.profile.humanoid();return (recipe==null||!recipe.enabled(Avatars.Parameter.REPLACEMENT_ACTIVATION)||ClientAvatarFreeTouchRender.activates(binding))&&ClientAvatarFreeTouchRender.foreground(binding.token(),ClientAvatarRuntime.frameGeneration());}
 static Avatars.Binding binding(LivingEntityRenderState state){ActorIdentity actor=actors.get(state);Live selected=actor==null?null:select(actor::matches);return selected==null?null:selected.binding;}
 /** Retire only the exact visual token retained by a normal released reaction. */
 static boolean reserveVisual(UUID token){if(retiredTouchTargets.contains(token))return false;if(touchTargets.contains(token))return true;if(touchTargets.size()>=1024)return false;touchTargets.add(token);return true;}
 static void retireVisual(UUID token){if(touchTargets.contains(token))retiredTouchTargets.add(token);bindings.remove(token);if(stopped.size()<128)stopped.put(token,now()+30000);ClientAvatarRuntime.retainBindings(Set.copyOf(bindings.keySet()));}
 public static boolean contactBinding(UUID token,UUID actor,String hash,long minimumRevision){
  Live live=bindings.get(token);return live!=null&&select(id->id.equals(actor),false)==live&&live.expires>now()&&live.binding.actor().equals(actor)&&live.binding.profileHash().equals(hash)&&live.binding.revision()>=minimumRevision;
 }
 public static boolean contactBindingInWorld(UUID token,UUID actor,String hash,long minimumRevision){var minecraft=net.minecraft.client.Minecraft.getInstance();var level=minecraft==null?null:minecraft.level;Live live=bindings.get(token);return level!=null&&live!=null&&live.binding.placement()!=null&&live.binding.placement().dimension().equals(level.dimension().identifier().toString())&&contactBinding(token,actor,hash,minimumRevision);}
 public static boolean acceptsRig(UUID actor,dev.expertbridge.api.Animations.Rig rig){
  if(!rig.id().equals(dev.expertbridge.api.AvatarRigSchema.ID)||rig.version()!=1)return false;
  for(Live live:bindings.values())if(live.expires>now()&&matchesActor(actor,live.binding.actor())){Asset a=assets.get(live.binding.profileHash());if(a!=null&&a.profile.mode()==Avatars.Mode.REPLACE&&a.profile.humanoid()!=null)return true;}return false;
 }
 private static boolean matchesActor(UUID actor,UUID target){
  if(actor.equals(target))return true;
  for(var identity:actors.values())if(identity.matches(actor)&&identity.matches(target))return true;
  return false;
 }
 public static void tick(){ClientAvatarPeerControl.tick();ClientAvatarContactInput.tick();long now=now();bindings.values().removeIf(v->v.expires<=now);stopped.values().removeIf(v->v<=now);pending.values().removeIf(v->now-v.born>10000);preparePins.values().removeIf(expiry->expiry<=now);ClientAvatarRuntime.retainBindings(Set.copyOf(bindings.keySet()));}
 public static void receive(byte[] bytes){if(!ClientBridge.active())return;try{AvatarWire.Message message=AvatarWire.decode(bytes);long epoch=ClientBridge.epoch();
  if(message instanceof AvatarWire.Asset a&&a.epoch()==epoch)asset(a);
  else if(message instanceof AvatarWire.Bind b&&b.epoch()==epoch)bind(b);
  else if(message instanceof AvatarWire.Prepare p&&p.epoch()==epoch)prepare(p);
  else if(message instanceof AvatarWire.Stop s&&s.epoch()==epoch){bindings.remove(s.token());ClientAvatarRuntime.retainBindings(Set.copyOf(bindings.keySet()));if(stopped.size()<128)stopped.put(s.token(),now()+30000);}
 }catch(IllegalArgumentException invalid){com.mojang.logging.LogUtils.getLogger().warn("Rejected avatar packet: {}",invalid.getMessage());}}
 public static boolean pinPreview(UUID session,String node,String hash){if(!assets.containsKey(hash))return false;var key=new PreviewKey(session,node);if(!previewPins.containsKey(key)&&previewPins.size()>=32)return false;previewPins.put(key,hash);return true;}
 public static void unpinPreview(UUID session,String node){previewPins.remove(new PreviewKey(session,node));}
 private static boolean pinned(String hash){long time=now();if(preparePins.getOrDefault(hash,0L)>time||previewPins.containsValue(hash))return true;for(Live live:bindings.values())if(live.expires>time&&live.binding.profileHash().equals(hash))return true;return false;}
 private static void evicted(String hash){preparePins.remove(hash);if(ClientBridge.active())ClientBridge.send(new Wire.AvatarData(AvatarWire.encode(new AvatarWire.Evicted(ClientBridge.epoch(),hash))));}
 private static void prepare(AvatarWire.Prepare request){long time=now();preparePins.values().removeIf(expiry->expiry<=time);if(!assets.containsKey(request.hash())||!preparePins.containsKey(request.hash())&&preparePins.size()>=32)return;preparePins.put(request.hash(),time+30000);ClientBridge.send(new Wire.AvatarData(AvatarWire.encode(new AvatarWire.AssetReady(request.epoch(),request.hash(),request.request()))));}
 private static void asset(AvatarWire.Asset a){if(assets.containsKey(a.hash()))return;Pending p=pending.get(a.hash());
  if(p==null){if(a.offset()!=0||pending.size()>=4)return;p=new Pending(a.total());pending.put(a.hash(),p);}
  if(p.total!=a.total()||p.data.size()!=a.offset()){pending.remove(a.hash());throw new IllegalArgumentException("Avatar chunk order");}
  p.data.writeBytes(a.bytes());if(p.data.size()!=p.total)return;pending.remove(a.hash());byte[] data=p.data.toByteArray();
  if(!AvatarProfiles.hash(data).equals(a.hash()))throw new IllegalArgumentException("Avatar asset hash");Avatars.Profile profile=AvatarProfiles.decode(data);
  if(!SUPPORT.accepts(profile)||profile.mode()==Avatars.Mode.REPLACE&&(profile.humanoid()==null||profile.humanoid().value(Avatars.Parameter.FIRST_PERSON_VIEW)==0))throw new IllegalArgumentException("Unsupported avatar profile capabilities");
  if(!assets.put(a.hash(),new Asset(profile,data.length),data.length,LegacyClientAvatars46::pinned,LegacyClientAvatars46::evicted))throw new IllegalArgumentException("Avatar cache budget: all candidates referenced");
 }
 private static void bind(AvatarWire.Bind packet){var b=packet.binding();if(stopped.containsKey(b.token())||retiredTouchTargets.contains(b.token()))return;Asset asset=assets.get(b.profileHash());if(asset==null||!SUPPORT.accepts(asset.profile)||asset.profile.humanoid()!=null&&b.placement()==null)return;
  Live prior=bindings.get(b.token());if(prior!=null&&(b.revision()<=prior.binding.revision()||!b.actor().equals(prior.binding.actor())||!b.profileHash().equals(prior.binding.profileHash())||!Objects.equals(b.placement(),prior.binding.placement())))return;
  if(prior==null&&bindings.size()>=64)return;
  bindings.values().removeIf(v->v.binding.actor().equals(b.actor())&&!v.binding.token().equals(b.token())&&nativeLane(v.binding.profileHash())==nativeLane(b.profileHash()));bindings.put(b.token(),new Live(b,now()+packet.leaseMillis()));ClientAvatarRuntime.retainBindings(Set.copyOf(bindings.keySet()));
  ClientBridge.send(new Wire.AvatarData(AvatarWire.encode(new AvatarWire.Ready(packet.epoch(),b))));
 }
}

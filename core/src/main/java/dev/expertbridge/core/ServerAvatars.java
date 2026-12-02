package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** Explicit capability admission. One namespace owns each viewer/actor binding. */
public final class ServerAvatars implements Avatars {
 private final Thread thread=Thread.currentThread();private final Predicate<UUID> active;private final BiConsumer<UUID,byte[]> send;private final LongSupplier clock;private final ExactRetirements retiring;
 public interface SourceAuthority{boolean owns(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference source);default boolean ownsStream(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference source){return false;}default boolean ownsAvatarStream(UUID viewer,ActionId owner,UUID actor,ActorControl.Reference source){return false;}}
 private final SourceAuthority sourceAuthority;
 private record Peer(long epoch,Support support){}
 private record Asset(ActionId owner,Profile profile,byte[] bytes){}
 private static final class Live {UUID viewer;ActionId owner;Binding binding;long epoch,expires;long readyRevision;boolean gated;ActorControl.Reference source;}
 private final Map<UUID,Peer> peers=new HashMap<>();private final Map<String,Asset> profiles=new HashMap<>();private final Map<UUID,Live> bindings=new HashMap<>();
 private record Preparation(UUID request,long expires){}
 private final Map<UUID,Map<String,Preparation>> preparing=new HashMap<>();private final Map<UUID,Map<String,Long>> prepared=new HashMap<>();
 private final Set<UUID> initialSourcePeers=new HashSet<>(),initialSourceOffers=new HashSet<>();
 private record InitialStreamPeer(long epoch,boolean acknowledged,UUID offerId){}
 private final Map<UUID,InitialStreamPeer> initialStreams=new HashMap<>();
 private record EquipmentLightingPeer(long epoch,boolean acknowledged,UUID offerId){}
 private final Map<UUID,EquipmentLightingPeer> equipmentLighting=new HashMap<>();
 private int bytes;
 public ServerAvatars(Predicate<UUID> active,BiConsumer<UUID,byte[]> send,LongSupplier clock){this(active,send,clock,(v,o,a,r)->false);}
 public ServerAvatars(Predicate<UUID> active,BiConsumer<UUID,byte[]> send,LongSupplier clock,SourceAuthority sourceAuthority){this.sourceAuthority=Objects.requireNonNull(sourceAuthority);this.active=Objects.requireNonNull(active);this.send=Objects.requireNonNull(send);this.clock=Objects.requireNonNull(clock);retiring=new ExactRetirements(send,clock);}
 private void check(){if(Thread.currentThread()!=thread)throw new IllegalStateException("Avatar server thread");}
 private static byte[] packet(AvatarWire.Message message){return Wire.encode(new Wire.AvatarData(AvatarWire.encode(message)));}
 private void emit(UUID viewer,AvatarWire.Message message){send.accept(viewer,packet(message));}
 public void negotiate(UUID viewer,long epoch,Support support){
  check();Objects.requireNonNull(support);var failures=new ExactRetirements.Failures();boolean accepted=false;
  try{accepted=active.test(viewer)&&epoch>0&&support.version()==VERSION;}catch(RuntimeException failure){failures.add(failure);}
  Peer old=peers.get(viewer);
  if(!accepted||old!=null&&(old.epoch!=epoch||!old.support.equals(support))){
   try{revokeViewer(viewer,failures);}finally{initialSourcePeers.remove(viewer);initialSourceOffers.remove(viewer);initialStreams.remove(viewer);equipmentLighting.remove(viewer);peers.remove(viewer);preparing.remove(viewer);prepared.remove(viewer);}
  }
  if(accepted){retiring.newEpoch(viewer,epoch);peers.put(viewer,new Peer(epoch,support));}
  failures.throwIfAny();
 }
 public Support support(UUID viewer){check();Peer p=peers.get(viewer);return p!=null&&active.test(viewer)&&peers.get(viewer)==p?p.support:Support.none();}
 public boolean initialSourceSupported(UUID viewer){check();Peer p=peers.get(viewer);return p!=null&&initialSourcePeers.contains(viewer)&&active.test(viewer)&&peers.get(viewer)==p;}
 /** One bounded offer per negotiated peer. Existing legacy decoder accepts this envelope. */
 public void offerInitialSource(UUID viewer,long epoch){check();Peer p=peers.get(viewer);if(p==null||p.epoch!=epoch||!active.test(viewer)||peers.get(viewer)!=p||!initialSourceOffers.add(viewer))return;
  try{emit(viewer,new AvatarWire.Features(epoch,new Support(AvatarWire.INITIAL_SOURCE_OFFER_VERSION,Set.of())));}catch(RuntimeException|Error failure){initialSourceOffers.remove(viewer);initialSourcePeers.remove(viewer);throw failure;}
 }
 public void initialSourceFeatures(UUID viewer,long epoch){check();Peer p=peers.get(viewer);if(p!=null&&p.epoch==epoch&&initialSourceOffers.contains(viewer)&&active.test(viewer)&&peers.get(viewer)==p)initialSourcePeers.add(viewer);}
 public boolean initialStreamSourceSupported(UUID viewer){check();Peer p=peers.get(viewer);InitialStreamPeer s=initialStreams.get(viewer);return p!=null&&s!=null&&s.epoch==p.epoch&&s.acknowledged&&initialSourcePeers.contains(viewer)&&active.test(viewer)&&peers.get(viewer)==p&&initialStreams.get(viewer)==s&&initialSourcePeers.contains(viewer);}
 public void offerInitialStream(UUID viewer,long epoch){check();Peer p=peers.get(viewer);if(p==null||p.epoch!=epoch||!active.test(viewer)||peers.get(viewer)!=p||initialStreams.containsKey(viewer))return;
  InitialStreamPeer offered=new InitialStreamPeer(epoch,false,UUID.randomUUID());initialStreams.put(viewer,offered);
  try{emit(viewer,new AvatarWire.Features(epoch,new Support(AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of())));}catch(RuntimeException|Error failure){InitialStreamPeer current=initialStreams.get(viewer);if(current!=null&&current.offerId.equals(offered.offerId))initialStreams.remove(viewer,current);throw failure;}
 }
 public boolean consumeInitialStreamFeatures(UUID viewer,long epoch,AvatarWire.Features message){check();int version=message.support().version();if(version!=AvatarWire.INITIAL_STREAM_OFFER_VERSION&&version!=AvatarWire.INITIAL_STREAM_ACK_VERSION)return false;Peer p=peers.get(viewer);InitialStreamPeer s=initialStreams.get(viewer);if(message.epoch()==epoch&&version==AvatarWire.INITIAL_STREAM_ACK_VERSION&&message.support().capabilities().isEmpty()&&p!=null&&p.epoch==epoch&&s!=null&&s.epoch==epoch&&active.test(viewer)&&peers.get(viewer)==p&&initialStreams.get(viewer)==s)initialStreams.put(viewer,new InitialStreamPeer(epoch,true,s.offerId));return true;}
 public boolean equipmentLightingSupported(UUID viewer){check();Peer p=peers.get(viewer);EquipmentLightingPeer e=equipmentLighting.get(viewer);return p!=null&&e!=null&&e.epoch==p.epoch&&e.acknowledged&&active.test(viewer)&&peers.get(viewer)==p&&equipmentLighting.get(viewer)==e;}
 public void offerEquipmentLighting(UUID viewer,long epoch){
  check();Peer p=peers.get(viewer);if(p==null||p.epoch!=epoch||!active.test(viewer)||peers.get(viewer)!=p)return;
  EquipmentLightingPeer old=equipmentLighting.get(viewer);if(old!=null&&old.epoch==epoch)return;
  EquipmentLightingPeer offered=new EquipmentLightingPeer(epoch,false,UUID.randomUUID());equipmentLighting.put(viewer,offered);
  try{emit(viewer,new AvatarWire.Features(epoch,new Support(AvatarWire.EQUIPMENT_LIGHTING_OFFER_VERSION,Set.of())));}
  catch(RuntimeException|Error failure){EquipmentLightingPeer current=equipmentLighting.get(viewer);if(current!=null&&current.offerId.equals(offered.offerId))equipmentLighting.remove(viewer,current);throw failure;}
 }
 /** True means consumed, including invalid direction/epoch/caps. Never general-negotiate these versions. */
 public boolean consumeEquipmentLightingFeatures(UUID viewer,long sessionEpoch,AvatarWire.Features message){
  check();int version=message.support().version();if(version!=AvatarWire.EQUIPMENT_LIGHTING_OFFER_VERSION&&version!=AvatarWire.EQUIPMENT_LIGHTING_ACK_VERSION)return false;
  if(message.epoch()==sessionEpoch&&version==AvatarWire.EQUIPMENT_LIGHTING_ACK_VERSION&&message.support().capabilities().isEmpty())equipmentLightingFeatures(viewer,sessionEpoch);
  return true;
 }
 public void equipmentLightingFeatures(UUID viewer,long epoch){
  check();Peer p=peers.get(viewer);EquipmentLightingPeer e=equipmentLighting.get(viewer);
  if(p==null||p.epoch!=epoch||e==null||e.epoch!=epoch||e.acknowledged||!active.test(viewer)||peers.get(viewer)!=p||equipmentLighting.get(viewer)!=e)return;
  equipmentLighting.put(viewer,new EquipmentLightingPeer(epoch,true,e.offerId));
 }
 private boolean profileSupported(UUID viewer,Peer peer,Profile profile){return peer!=null&&active.test(viewer)&&peer.support.accepts(profile)&&(!AvatarEquipmentLighting.requiresExtension(profile)||equipmentLightingSupported(viewer))&&peers.get(viewer)==peer;}
 public String registerProfile(ActionId owner,Profile profile){check();Objects.requireNonNull(owner);byte[] data=AvatarProfiles.encode(profile);String hash=AvatarProfiles.hash(data);Asset old=profiles.get(hash);
  if(old!=null){if(!old.owner.equals(owner))throw new IllegalStateException("Avatar asset belongs to another owner");return hash;}
  if(profiles.size()>=128||bytes+data.length>32*1024*1024)throw new IllegalStateException("Avatar registry budget");profiles.put(hash,new Asset(owner,profile,data));bytes+=data.length;return hash;}
 public boolean prepare(UUID viewer,ActionId owner,String hash){check();Objects.requireNonNull(owner);Avatars.hash(hash);Asset asset=profiles.get(hash);if(asset==null||!asset.owner.equals(owner))throw new IllegalArgumentException("Unknown owned avatar profile");Peer peer=peers.get(viewer);if(peer==null||retiring.contains(viewer)||!active.test(viewer)||!profileSupported(viewer,peer,asset.profile))return false;if(profileReady(viewer,owner,hash))return true;
  var pending=preparing.computeIfAbsent(viewer,k->new HashMap<>());long now=clock.getAsLong();pending.values().removeIf(p->p.expires<=now);if(pending.containsKey(hash))return true;if(pending.size()>=32)return false;var preparation=new Preparation(UUID.randomUUID(),now+10000);pending.put(hash,preparation);
  try{transfer(viewer,peer,hash,asset);emit(viewer,new AvatarWire.Prepare(peer.epoch,hash,preparation.request));}
  catch(RuntimeException failure){pending.remove(hash,preparation);if(pending.isEmpty())preparing.remove(viewer);throw failure;}return true;}
 private void transfer(UUID viewer,Peer peer,String hash,Asset asset){for(int offset=0;offset<asset.bytes.length;offset+=AvatarWire.CHUNK){if(!profileSupported(viewer,peer,asset.profile))throw new UnsupportedOperationException("Avatar profile extension unavailable");emit(viewer,new AvatarWire.Asset(peer.epoch,hash,asset.bytes.length,offset,Arrays.copyOfRange(asset.bytes,offset,Math.min(asset.bytes.length,offset+AvatarWire.CHUNK))));}}
 public void assetReady(UUID viewer,AvatarWire.AssetReady ack){check();Peer peer=peers.get(viewer);var pending=preparing.get(viewer);Asset asset=profiles.get(ack.hash());Preparation preparation=pending==null?null:pending.get(ack.hash());if(peer==null||peer.epoch!=ack.epoch()||!active.test(viewer)||asset==null||!profileSupported(viewer,peer,asset.profile)||preparation==null||preparation.expires<=clock.getAsLong()||!preparation.request.equals(ack.request()))return;pending.remove(ack.hash());prepared.computeIfAbsent(viewer,k->new HashMap<>()).put(ack.hash(),preparation.expires);}
 public void evicted(UUID viewer,AvatarWire.Evicted event){check();Peer peer=peers.get(viewer);if(peer==null||peer.epoch!=event.epoch())return;var ready=prepared.get(viewer);if(ready!=null)ready.remove(event.hash());}
 public boolean profileReady(UUID viewer,ActionId owner,String hash){check();Avatars.hash(hash);Asset asset=profiles.get(hash);return active.test(viewer)&&asset!=null&&profileSupported(viewer,peers.get(viewer),asset.profile)&&asset.owner.equals(owner)&&prepared.getOrDefault(viewer,Map.of()).getOrDefault(hash,0L)>clock.getAsLong();}
 public Binding bind(UUID viewer,UUID actor,ActionId owner,String hash,int lease){return bind(viewer,actor,owner,hash,lease,null);}
 public Binding bind(UUID viewer,UUID actor,ActionId owner,String hash,int lease,Placement placement){return bind0(viewer,actor,owner,hash,lease,placement,false);}
 public Binding bindDormant(UUID viewer,UUID actor,ActionId owner,String hash,int lease,Placement placement){return bind0(viewer,actor,owner,hash,lease,placement,true);}
 private Binding bind0(UUID viewer,UUID actor,ActionId owner,String hash,int lease,Placement placement,boolean gated){check();Objects.requireNonNull(viewer);Objects.requireNonNull(actor);Objects.requireNonNull(owner);Avatars.hash(hash);AvatarWire.lease(lease);
  Asset asset=profiles.get(hash);if(asset==null||!asset.owner.equals(owner))throw new IllegalArgumentException("Unknown owned avatar profile");
  if(asset.profile.humanoid()!=null&&placement==null)throw new IllegalArgumentException("Imported avatar requires authoritative placement");
  Peer admittedPeer=peers.get(viewer);
  if(!profileSupported(viewer,admittedPeer,asset.profile))throw new UnsupportedOperationException("Avatar profile requires unavailable capabilities: "+asset.profile.required());
  if(peers.get(viewer)!=admittedPeer||profiles.get(hash)!=asset)throw new IllegalStateException("Avatar admission changed during support check");
  // Server implementation is intentionally no broader than client feature advertisement.
  if(asset.profile.mode()==Mode.REPLACE&&(asset.profile.humanoid()==null||asset.profile.humanoid().value(Parameter.FIRST_PERSON_VIEW)==0))throw new UnsupportedOperationException("Replacement requires implemented segmented recipe and explicit first-person policy");
  if(gated&&(!initialSourceSupported(viewer)||asset.profile.mode()!=Mode.REPLACE||asset.profile.humanoid()==null||asset.profile.humanoid().enabled(Parameter.REPLACEMENT_ACTIVATION)))throw new UnsupportedOperationException("Initial source gate needs separately negotiated replacement support, not free-touch activation");
  if(gated&&(peers.get(viewer)!=admittedPeer||profiles.get(hash)!=asset||!initialSourcePeers.contains(viewer)))throw new IllegalStateException("Initial gate admission changed during capability check");
  retiring.requireAdmission(viewer,bindings.size());
  Live previous=null;int n=0;for(Live l:bindings.values())if(l.viewer.equals(viewer)){n++;if(l.binding.actor().equals(actor)&&nativeLane(l.binding.profileHash())==(asset.profile.mode()==Mode.NATIVE_APPEARANCE)){if(!l.owner.equals(owner))throw new IllegalStateException("Avatar actor owned by another namespace");previous=l;}}
  if(gated&&previous!=null)throw new IllegalStateException("Dormant source gate cannot replace existing foreground; explicit handoff required");
  if(previous==null&&n>=64)throw new IllegalStateException("Avatar binding budget");
  Peer peer=peers.get(viewer);
  // Exact AssetReady pins the client cache for30s; our acknowledgement expires
  // at the original10s preparation deadline, never extended by a late ACK.
  long retainedAt=clock.getAsLong();
  if(peers.get(viewer)!=peer||profiles.get(hash)!=asset)throw new IllegalStateException("Avatar admission changed during cache check");
  if(prepared.getOrDefault(viewer,Map.of()).getOrDefault(hash,0L)<=retainedAt)transfer(viewer,peer,hash,asset);
  if(previous!=null)unbind(viewer,previous.binding.token());
  Live live=new Live();live.gated=gated;live.viewer=viewer;live.owner=owner;live.epoch=peer.epoch;live.binding=new Binding(UUID.randomUUID(),actor,hash,1,placement);live.expires=clock.getAsLong()+lease;bindings.put(live.binding.token(),live);
  try{emitBinding(live,lease);}
  catch(RuntimeException failure){failDelivery(live,failure);}return live.binding;}
 private void emitBinding(Live live,int lease){emit(live.viewer,live.gated?new AvatarWire.GatedBind(live.epoch,live.binding,lease,live.source):new AvatarWire.Bind(live.epoch,live.binding,lease));}
 public boolean revealInitialSource(UUID viewer,UUID token,ActorControl.Reference source){
  check();Objects.requireNonNull(source);Live live=bindings.get(token);Peer peer=peers.get(viewer);
  if(live==null||!live.gated||!live.viewer.equals(viewer)||peer==null||peer.epoch!=live.epoch)return false;
  Binding expected=live.binding;long time=clock.getAsLong();
  if(time>=live.expires||!active.test(viewer)||!sourceAuthority.owns(viewer,live.owner,live.binding.actor(),source))return false;
  boolean stream=sourceAuthority.ownsStream(viewer,live.owner,live.binding.actor(),source);
  if(stream&&(!initialStreamSourceSupported(viewer)||!sourceAuthority.ownsAvatarStream(viewer,live.owner,live.binding.actor(),source)))return false;
  if(!sourceAuthority.owns(viewer,live.owner,live.binding.actor(),source))return false;
  long checkedAt=clock.getAsLong();
  InitialStreamPeer streamPeer=initialStreams.get(viewer);
  if(bindings.get(token)!=live||live.binding!=expected||peers.get(viewer)!=peer||checkedAt>=live.expires||stream&&(!initialSourcePeers.contains(viewer)||streamPeer==null||streamPeer.epoch!=peer.epoch||!streamPeer.acknowledged))return false;
  if(source.equals(live.source))return true;
  live.source=source;live.binding=new Binding(token,expected.actor(),expected.profileHash(),Math.addExact(expected.revision(),1),expected.placement()); // Preserve only the prior genuine Ready: same token/profile/placement/epoch; bindingReady still requires the new revision.
  int remaining=(int)Math.min(30000,live.expires-checkedAt);if(remaining<50){unbind(viewer,token);return false;}
  try{emitBinding(live,remaining);}catch(RuntimeException failure){failDelivery(live,failure);}return true;
 }
 public boolean revealInitialStreamSource(UUID viewer,UUID token,ActorControl.Reference source){
  check();Objects.requireNonNull(source);Live live=bindings.get(token);Peer peer=peers.get(viewer);
  if(live==null||!live.gated||!live.viewer.equals(viewer)||peer==null||peer.epoch!=live.epoch||!initialStreamSourceSupported(viewer))return false;
  Binding expected=live.binding;boolean owned=sourceAuthority.ownsAvatarStream(viewer,live.owner,expected.actor(),source);
  InitialStreamPeer streamPeer=initialStreams.get(viewer);
  if(!owned||bindings.get(token)!=live||live.binding!=expected||peers.get(viewer)!=peer||streamPeer==null||streamPeer.epoch!=peer.epoch||!streamPeer.acknowledged||!initialSourcePeers.contains(viewer))return false;
  return revealInitialSource(viewer,token,source);
 }
 public void ready(UUID viewer,AvatarWire.Ready ready){check();Peer peer=peers.get(viewer);Live live=bindings.get(ready.binding().token());if(peer!=null&&peer.epoch==ready.epoch()&&live!=null&&live.viewer.equals(viewer)&&live.binding.equals(ready.binding())&&live.expires>clock.getAsLong()&&active.test(viewer))live.readyRevision=live.binding.revision();}
 public boolean bindingReady(UUID viewer,UUID token){check();Live live=bindings.get(token);return live!=null&&live.viewer.equals(viewer)&&live.readyRevision==live.binding.revision()&&live.expires>clock.getAsLong()&&active.test(viewer);}
 public boolean ownedReady(UUID viewer,UUID token,UUID actor,ActionId owner,String hash,long minimumRevision){check();Live live=bindings.get(token);return live!=null&&!parked(live)&&live.viewer.equals(viewer)&&live.readyRevision>=minimumRevision&&minimumRevision>=1&&live.expires>clock.getAsLong()&&active.test(viewer)&&live.owner.equals(owner)&&live.binding.actor().equals(actor)&&live.binding.profileHash().equals(hash)&&live.binding.revision()>=minimumRevision;}
 /** Exact original foreground binding only; never grants access to a parked native owner. */
 public boolean retainedTouchReady(UUID viewer,long epoch,ActionId owner,AvatarContacts.BindingRef target){check();Peer peer=peers.get(viewer);Asset asset=profiles.get(target.hash());if(peer==null||peer.epoch!=epoch||asset==null||!asset.owner.equals(owner)||asset.profile.mode()!=Mode.REPLACE||asset.profile.humanoid()==null||!ownedReady(viewer,target.token(),target.actor(),owner,target.hash(),target.revision()))return false;return peer.support.accepts(new MutableHumanoidAppearance(true,2,true,0,0,0,2,.5f).merge(asset.profile));}
 public boolean retainedTouchAppearance(UUID viewer,long epoch,ActionId owner,AvatarContacts.BindingRef target,MutableHumanoidAppearance appearance){check();if(!retainedTouchReady(viewer,epoch,owner,target))return false;return support(viewer).accepts(appearance.merge(profiles.get(target.hash()).profile));}
 private boolean parked(Live live){if(!nativeLane(live.binding.profileHash()))return false;for(Live other:bindings.values())if(other.viewer.equals(live.viewer)&&other.binding.actor().equals(live.binding.actor())&&other.expires>clock.getAsLong()&&!nativeLane(other.binding.profileHash()))return true;return false;}
 private boolean nativeLane(String hash){Asset a=profiles.get(hash);return a!=null&&a.profile.mode()==Mode.NATIVE_APPEARANCE;}
 public boolean admitsRig(String owner,UUID actor,UUID viewer){check();for(Live live:bindings.values())if((viewer==null||live.viewer.equals(viewer))&&live.binding.actor().equals(actor)&&live.owner.value().startsWith(owner+":")&&live.readyRevision>=1&&live.expires>clock.getAsLong()&&active.test(live.viewer)){Asset asset=profiles.get(live.binding.profileHash());if(asset!=null&&asset.profile.mode()==Mode.REPLACE&&asset.profile.humanoid()!=null&&live.binding.placement()!=null)return true;}return false;}
 private void failDelivery(Live live,RuntimeException failure){
  var failures=new ExactRetirements.Failures();failures.add(failure);
  failures.run(()->unbind(live.viewer,live.binding.token()));failures.throwIfAny();
 }
 public boolean renew(UUID viewer,UUID token,int lease){
  check();AvatarWire.lease(lease);Live live=bindings.get(token);if(live==null||!live.viewer.equals(viewer))return false;
  try{
   Peer peer=peers.get(viewer);
   if(!active.test(viewer)||peer==null||peer.epoch!=live.epoch){unbind(viewer,token);return false;}
   if(retiring.contains(viewer))return false;
   long now=clock.getAsLong();if(bindings.get(token)!=live)return false;if(now>=live.expires){unbind(viewer,token);return false;}long expires=Math.addExact(now,lease);
   live.binding=new Binding(token,live.binding.actor(),live.binding.profileHash(),Math.addExact(live.binding.revision(),1),live.binding.placement());
   live.expires=expires;
   emitBinding(live,lease);
  }catch(RuntimeException failure){failDelivery(live,failure);}return true;
 }
 public void unbind(UUID viewer,UUID token){
  check();Live live=bindings.get(token);if(live==null||!live.viewer.equals(viewer))return;
  bindings.remove(token);
  retiring.retire(viewer,live.epoch,token,live.owner,packet(new AvatarWire.Stop(live.epoch,token)));
 }
 /** Released-ledger teardown: remove now, send through the existing bounded tick queue. */
 void unbindRetained(UUID viewer,UUID token){check();Live live=bindings.get(token);if(live==null||!live.viewer.equals(viewer))return;bindings.remove(token);retiring.queuedRetire(viewer,live.epoch,token,live.owner,packet(new AvatarWire.Stop(live.epoch,token)));}
 public void stopOwner(ActionId owner){
  check();Objects.requireNonNull(owner);var failures=new ExactRetirements.Failures();
  try{for(Live live:List.copyOf(bindings.values()))if(live.owner.equals(owner))failures.run(()->unbind(live.viewer,live.binding.token()));}
  finally{
   // Registry/preparation ownership cannot outlive its closed owner, even when a Stop fails.
   // Retiring identities continue to reserve client admission independently of these assets.
   for(String hash:List.copyOf(profiles.keySet()))if(profiles.get(hash).owner.equals(owner)){
    bytes-=profiles.remove(hash).bytes.length;
    prepared.values().forEach(map->map.remove(hash));preparing.values().forEach(map->map.remove(hash));
   }
  }
  failures.throwIfAny();
 }
 private void revokeViewer(UUID viewer,ExactRetirements.Failures failures){
  for(Live live:List.copyOf(bindings.values()))if(live.viewer.equals(viewer))failures.run(()->unbind(viewer,live.binding.token()));
 }
 /** Actual connection teardown. Same-epoch capability changes retain exact cleanup quarantine. */
 public void disconnect(UUID viewer){
  check();var failures=new ExactRetirements.Failures();
  try{revokeViewer(viewer,failures);}
  finally{initialSourcePeers.remove(viewer);initialSourceOffers.remove(viewer);initialStreams.remove(viewer);equipmentLighting.remove(viewer);peers.remove(viewer);preparing.remove(viewer);prepared.remove(viewer);retiring.disconnect(viewer);}
  failures.throwIfAny();
 }
 public void tick(){
  check();long now=clock.getAsLong();var failures=new ExactRetirements.Failures();
  prepared.values().forEach(map->map.values().removeIf(expiry->expiry<=now));preparing.values().forEach(map->map.values().removeIf(p->p.expires<=now));
  retiring.deferSends(true);
  try{
   for(Live live:List.copyOf(bindings.values())){
    boolean valid=false;
    try{valid=now<live.expires&&active.test(live.viewer);}catch(RuntimeException failure){failures.add(failure);}
    if(!valid)failures.run(()->unbind(live.viewer,live.binding.token()));
   }
  }finally{retiring.deferSends(false);}
  retiring.tick(now,failures);failures.throwIfAny();
 }
}

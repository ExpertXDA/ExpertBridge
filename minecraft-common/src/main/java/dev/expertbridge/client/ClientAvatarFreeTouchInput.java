package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.*;
import java.util.*;
/** Explicit owned grants only. Initiator mouse movement remains vanilla; the server computes all hits/forces. */
public final class ClientAvatarFreeTouchInput {
 private record Live(AvatarFreeTouches.Grant grant,long expires,long received,int version){}
 private static final class Withdrawal{final FreeTouchWire.Input request;final long deadline;long next;int attempts;Withdrawal(FreeTouchWire.Input request,long now){this.request=request;deadline=now+10000;next=now;}}
 private static final Map<UUID,Withdrawal> withdrawals=new HashMap<>();
 private static final Map<UUID,Live> grants=new LinkedHashMap<>();
 private static final Set<UUID> revoked=new HashSet<>();private static boolean exhausted;
 public record HudState(boolean present,boolean held,int zone,int mode){public static final HudState ABSENT=new HudState(false,false,-1,0);}
 private record PickKey(long frame,UUID token,long revision,net.minecraft.world.phys.Vec3 target,float body,float head,float pitch,boolean crouching,boolean slim,net.minecraft.world.phys.Vec3 eye,net.minecraft.world.phys.Vec3 direction){}
 private static PickKey pickKey;private static dev.expertbridge.avatar.freetouch.ProgrammedPicking.Hit picked;
 /** Uses the same native pick as PRESS/MODE. No pose sampler and no state mutation/network send. */
 public static HudState hud(ActionId owner,UUID scene){if(!connected())return HudState.ABSENT;for(var l:grants.values()){var g=l.grant;if(g.owner().equals(owner)&&g.scene().equals(scene)&&ClientBridge.now()<l.expires&&binding(g.actor())&&binding(g.target())){var s=g.state();var h=g.inputEnabled()&&!s.held()?hit(l):null;return new HudState(true,s.held(),s.held()?s.zone():h==null?-1:h.zone(),s.mode());}}return HudState.ABSENT;}
 private static Object world;
 private static long fenceEpoch=Long.MIN_VALUE,epoch=-1,sequence,lastHeldTick=Long.MIN_VALUE;private static boolean pressed;
 private ClientAvatarFreeTouchInput(){}
 public static boolean supported(){return ClientAvatarContactInput.supported();}
 private static boolean connected(){var m=Minecraft.getInstance();return ClientBridge.active()&&m.player!=null&&m.level!=null;}
 private static boolean focus(){var m=Minecraft.getInstance();return m.screen==null&&m.getOverlay()==null&&m.isWindowActive()&&m.mouseHandler.isMouseGrabbed();}
 private static boolean local(UUID actor){var m=Minecraft.getInstance();if(m.player==null)return false;String name=m.player.getGameProfile().name();var c=m.getConnection();var info=c==null?null:c.getPlayerInfoIgnoreCase(name);return PlayerVisualIdentity.matchesLocal(m.player.getUUID(),name,info==null?null:info.getProfile().id(),actor);}
 private static boolean binding(AvatarContacts.BindingRef b){return ClientAvatars.contactBindingInWorld(b.token(),b.actor(),b.hash(),b.revision());}
 private static Live input(){for(var l:grants.values())if(l.grant.inputEnabled())return l;return null;}
 public static void reset(){long current=ClientBridge.epoch();if(fenceEpoch!=current){revoked.clear();exhausted=false;fenceEpoch=current;}else for(UUID token:List.copyOf(grants.keySet()))revoke(token);pickKey=null;picked=null;grants.clear();withdrawals.clear();epoch=-1;world=null;sequence=0;pressed=false;lastHeldTick=Long.MIN_VALUE;ClientAvatarFreeTouchRender.reset();}
 /** Token/recipient/binding/freshness gate for an explicitly granted camera policy. */
 public static boolean cameraAuthorized(UUID token,UUID recipient){tick();Live l=grants.get(token);return l!=null&&local(recipient)&&dev.expertbridge.core.FreeTouchViewPolicy.authorized(l.grant,token,recipient,epoch,ClientBridge.epoch(),ClientBridge.now(),l.expires,l.received,Minecraft.getInstance().level.getGameTime(),binding(l.grant.actor())&&binding(l.grant.target()));}
 private static void release(UUID token){release(token,false);}
 private static void release(UUID token,boolean confirmed){withdrawals.remove(token);revoke(token);Live l=grants.remove(token);if(l==null){if(confirmed)ack(token,ClientAvatarFreeTouchRender.released(token)?FreeTouchWire.VisualPhase.RELEASED:FreeTouchWire.VisualPhase.RETIRED,0);return;}pickKey=null;picked=null;if(l.grant.inputEnabled())pressed=false;ClientAvatarFreeTouchRender.release(token,Minecraft.getInstance().level.getGameTime(),()->{ClientAvatars.retireVisual(l.grant.target().token());if(l.version>=AvatarFreeTouches.RELEASE_VERSION)ack(token,FreeTouchWire.VisualPhase.RETIRED,0);});if(confirmed&&l.version>=AvatarFreeTouches.RELEASE_VERSION)ack(token,FreeTouchWire.VisualPhase.RELEASED,0);}
 private static void revoke(UUID token){if(revoked.size()>=1024&&!revoked.contains(token)){exhausted=true;return;}revoked.add(token);}
 private static void remove(UUID token){withdrawals.remove(token);pickKey=null;picked=null;Live removed=grants.remove(token);if(removed!=null){if(removed.grant.inputEnabled())pressed=false;ClientAvatars.retireVisual(removed.grant.target().token());}ClientAvatarFreeTouchRender.stop(token);revoke(token);}
 private static void hardClear(){withdrawals.clear();for(UUID token:List.copyOf(grants.keySet()))remove(token);ClientAvatarFreeTouchRender.reset();pressed=false;pickKey=null;picked=null;}
 public static void tick(){long e=ClientBridge.epoch(),now=ClientBridge.now();if(epoch!=e){reset();epoch=e;}if(!connected()){hardClear();world=null;return;}if(world!=Minecraft.getInstance().level){hardClear();world=Minecraft.getInstance().level;}
  for(var l:new ArrayList<>(grants.values()))if(now>=l.expires||!binding(l.grant.actor())||!binding(l.grant.target()))remove(l.grant.token());
  for(var entry:List.copyOf(withdrawals.entrySet())){var withdrawal=entry.getValue();if(now>=withdrawal.deadline){withdrawals.remove(entry.getKey());ClientBridge.recordError("Free-touch stop confirmation timed out; local controls remain released.");}else if(now>=withdrawal.next)attempt(withdrawal,now);}
  Live local=input();if(!focus()){if(local!=null&&pressed)send(local,AvatarFreeTouches.Kind.RELEASE,0);pressed=false;}else if(local!=null&&pressed&&local.grant.state().held()){
   long tick=Minecraft.getInstance().level.getGameTime();if(tick-lastHeldTick>=3){send(local,AvatarFreeTouches.Kind.HELD,0);lastHeldTick=tick;}}
  ClientAvatarFreeTouchRender.tick(Minecraft.getInstance().level.getGameTime(),g->binding(g.target()));
  if(exhausted){for(UUID token:List.copyOf(grants.keySet()))remove(token);ClientAvatarFreeTouchRender.reset();}
 }
 public static void receive(byte[] payload){if(!ClientBridge.active())return;try{tick();var p=FreeTouchWire.decode(payload);if(p instanceof FreeTouchWire.Set set)accept(set.epoch(),set.grant(),set.version());else if(p instanceof FreeTouchWire.Release release&&release.epoch()==epoch)release(release.token(),true);else if(p instanceof FreeTouchWire.TailAppearance update&&update.epoch()==epoch)ClientAvatarFreeTouchRender.appearance(update,ClientAvatarFreeTouchInput::applied);else if(p instanceof FreeTouchWire.Stop stop&&stop.epoch()==epoch)remove(stop.token());}catch(IllegalArgumentException bad){com.mojang.logging.LogUtils.getLogger().warn("Rejected free touch: {}",bad.getMessage());}}
 public static boolean accept(long e,AvatarFreeTouches.Grant g){return accept(e,g,AvatarFreeTouches.VERSION);}
 public static boolean accept(long e,AvatarFreeTouches.Grant g,int version){tick();if(version!=AvatarFreeTouches.VERSION)return false;if(!supported()||!connected()||e!=epoch||exhausted||revoked.contains(g.token())||!binding(g.actor())||!binding(g.target())||g.inputEnabled()&&!local(g.actor().actor()))return false;
  Live old=grants.get(g.token());if(old==null){if(grants.size()>=16||g.inputEnabled()&&input()!=null)return false;for(var l:grants.values())if(l.grant.target().actor().equals(g.target().actor()))return false;}
  else{var p=old.grant;if(old.version!=version||!p.scene().equals(g.scene())||!p.owner().equals(g.owner())||!p.actor().equals(g.actor())||!p.target().equals(g.target())||p.inputEnabled()!=g.inputEnabled()||!p.settings().equals(g.settings())||g.revision()<=p.revision()||g.state().sequence()<p.state().sequence()||g.state().sequence()==p.state().sequence()&&!g.state().equals(p.state()))return false;}
  if(!ClientAvatars.reserveVisual(g.target().token())||!ClientAvatarFreeTouchRender.accept(g,Minecraft.getInstance().level.getGameTime(),version))return false;grants.put(g.token(),new Live(g,ClientBridge.now()+g.leaseMillis(),Minecraft.getInstance().level.getGameTime(),version));return true;
 }
 private static void ack(UUID token,FreeTouchWire.VisualPhase phase,long revision){if(!ClientBridge.active()||epoch!=ClientBridge.epoch())return;try{ClientBridge.send(new Wire.FreeTouchData(FreeTouchWire.encode(new FreeTouchWire.VisualAck(epoch,token,phase,revision))));}catch(RuntimeException failed){com.mojang.logging.LogUtils.getLogger().warn("Free-touch visual acknowledgement failed: {}",failed.getMessage());}}
 static void applied(UUID token,long revision){ack(token,FreeTouchWire.VisualPhase.APPLIED,revision);}
 /** Native pause-menu opening is participant withdrawal, not merely a mouse release.
  * Revoke locally before transmission; bounded same-sequence retries await Release/Stop. */
 public static void screenOpening(net.minecraft.client.gui.screens.Screen next){if(!(next instanceof net.minecraft.client.gui.screens.PauseScreen))return;tick();
  for(Live live:List.copyOf(grants.values()))if(live.version>=AvatarFreeTouches.RELEASE_VERSION&&(local(live.grant.actor().actor())||local(live.grant.target().actor()))){
   UUID token=live.grant.token();long now=ClientBridge.now();var request=new FreeTouchWire.Input(epoch,token,++sequence,AvatarFreeTouches.Kind.STOP,0);release(token);
   if(withdrawals.size()>=16){ClientBridge.recordError("Free-touch stop request budget exhausted; local controls remain released.");continue;}
   var withdrawal=new Withdrawal(request,now);withdrawals.put(token,withdrawal);attempt(withdrawal,now);
  }
 }
 private static void attempt(Withdrawal withdrawal,long now){if(withdrawal.attempts>=20){withdrawal.next=withdrawal.deadline;return;}withdrawal.attempts++;withdrawal.next=now+500;
  try{ClientBridge.send(new Wire.FreeTouchData(FreeTouchWire.encode(withdrawal.request)));}catch(RuntimeException failed){com.mojang.logging.LogUtils.getLogger().warn("Free-touch stop delivery pending: {}",failed.getMessage());}
 }
 private static void send(Live l,AvatarFreeTouches.Kind kind,int value){try{ClientBridge.send(new Wire.FreeTouchData(FreeTouchWire.encode(new FreeTouchWire.Input(epoch,l.grant.token(),++sequence,kind,value))));}catch(RuntimeException failed){com.mojang.logging.LogUtils.getLogger().warn("Free-touch input delivery failed: {}",failed.getMessage());}}
 private static dev.expertbridge.avatar.freetouch.ProgrammedPicking.Hit hit(Live l){
  var m=Minecraft.getInstance();var target=local(l.grant.target().actor())?m.player:m.level.getPlayerByUUID(l.grant.target().actor());
  if(!(target instanceof net.minecraft.client.player.AbstractClientPlayer player))return null;
  var origin=target.position();var eye=m.player.getEyePosition();var direction=m.player.getLookAngle();
  boolean slim=ClientAvatarArmStyle.slim(l.grant.target().actor(),player.getSkin());
  var key=new PickKey(ClientAvatarRuntime.frameGeneration(),l.grant.token(),l.grant.revision(),origin,target.yBodyRot,target.yHeadRot,target.getXRot(),target.isCrouching(),slim,eye,direction);
  if(key.equals(pickKey))return picked;
  pickKey=key;return picked=dev.expertbridge.avatar.freetouch.ProgrammedPicking.pick(l.grant.settings().pick(),new dev.expertbridge.avatar.freetouch.TouchVec(origin.x,origin.y,origin.z),target.yBodyRot,net.minecraft.util.Mth.clamp(net.minecraft.util.Mth.wrapDegrees(target.yHeadRot-target.yBodyRot),-65,65),target.getXRot(),target.isCrouching(),slim,new dev.expertbridge.avatar.freetouch.TouchVec(eye.x,eye.y,eye.z),new dev.expertbridge.avatar.freetouch.TouchVec(direction.x,direction.y,direction.z));
 }
 public static boolean button(MouseButtonInfo info,int action){tick();Live l=input();if(l==null||!focus()||!Minecraft.getInstance().options.keyAttack.matchesMouse(new MouseButtonEvent(0,0,info)))return false;
  if(action==0){if(pressed)send(l,AvatarFreeTouches.Kind.RELEASE,0);pressed=false;return true;}
  if(action==1&&!pressed&&Minecraft.getInstance().player.getMainHandItem().isEmpty()&&hit(l)!=null){pressed=true;lastHeldTick=Minecraft.getInstance().level.getGameTime();send(l,AvatarFreeTouches.Kind.PRESS,0);}return true;
 }
 public static boolean scroll(double amount){tick();Live l=input();if(l==null||!focus())return false;if(amount!=0){var s=l.grant.state();var hit=hit(l);int zone=s.held()?s.zone():hit==null?-1:hit.zone();if(l.grant.settings().scrollZones().contains(zone)&&l.grant.settings().modes()>1)send(l,AvatarFreeTouches.Kind.MODE,(s.mode()+1)%l.grant.settings().modes());}return true;}
 // No tick()/input/telemetry side effects. Retained grants conservatively exclude presentation.
 static boolean relativeConflict(UUID a,UUID b){for(var l:grants.values()){var g=l.grant;if(g.actor().actor().equals(a)||g.target().actor().equals(a)||g.actor().actor().equals(b)||g.target().actor().equals(b))return true;}return ClientAvatarFreeTouchRender.relativeConflict(a,b);}
}

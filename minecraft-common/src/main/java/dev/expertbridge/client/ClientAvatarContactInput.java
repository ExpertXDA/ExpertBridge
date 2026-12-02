package dev.expertbridge.client;
import dev.expertbridge.api.AvatarContacts;
import dev.expertbridge.core.AvatarContactWire;
import dev.expertbridge.core.Wire;
import dev.expertbridge.core.PlayerVisualIdentity;
import dev.expertbridge.avatar.contact.ContactState;
import net.minecraft.client.Minecraft;
import java.util.*;
/** Verified server scene grants are the sole activation source. Camera deltas only modify one. */
public final class ClientAvatarContactInput {
 private static final Map<UUID,AvatarContacts.Grant> grants=new LinkedHashMap<>();
 private static final Map<UUID,Long> revoked=new HashMap<>();
 private static final StoppedTokenFence stopped=new StoppedTokenFence(128,30000);
 private static boolean quarantined;
 private static long epoch=-1,lastSent,sequence,lastTelemetryTick=Long.MIN_VALUE;private static float pressure;
 private ClientAvatarContactInput(){}
 public static boolean supported(){return ClientAvatars.SUPPORT.capabilities().containsAll(java.util.Set.of(dev.expertbridge.api.Avatars.Capability.FULL_REPLACEMENT,dev.expertbridge.api.Avatars.Capability.CONTACT_DEFORMATION,dev.expertbridge.api.Avatars.Capability.LOCAL_SURFACE_PICKING));}
 private static final ClientAvatarContactControl.Authority AUTHORITY=new ClientAvatarContactControl.Authority(){
  public boolean binding(UUID actor,UUID token,long revision){for(var g:grants.values())for(var b:List.of(g.actor(),g.target()))if(b.actor().equals(actor)&&b.token().equals(token)&&b.revision()==revision)return ClientAvatars.contactBinding(token,actor,b.hash(),revision);return false;}
  public boolean scene(String owner,UUID token,UUID actor,UUID target){var g=grants.get(token);return g!=null&&g.owner().value().equals(owner)&&g.actor().actor().equals(actor)&&g.target().actor().equals(target);}
 };
 private static boolean focused(){var mc=Minecraft.getInstance();return mc.screen==null&&mc.getOverlay()==null&&mc.isWindowActive()&&mc.mouseHandler.isMouseGrabbed();}
 private static boolean connected(){var mc=Minecraft.getInstance();return ClientBridge.active()&&mc.player!=null&&mc.level!=null;}
 public static void reset(){grants.clear();revoked.clear();stopped.clear();epoch=-1;quarantined=false;pressure=0;lastSent=sequence=0;lastTelemetryTick=Long.MIN_VALUE;ClientAvatarContactControl.reset();}
 public static void tick(){
  long current=ClientBridge.epoch(),now=ClientBridge.now();if(epoch!=current){reset();epoch=current;}
  boolean live=connected(),focus=live&&focused();
  if(!focus){pressure=0;for(var g:new ArrayList<>(grants.values()))if(g.inputEnabled()){revoked.put(g.token(),now+30000);grants.remove(g.token());}}
  ClientAvatarContactControl.tick(current,now,focus,live,AUTHORITY);
  for(var g:new ArrayList<>(grants.values()))if(!ClientAvatarContactControl.interested(g.actor().actor())){grants.remove(g.token());revoked.put(g.token(),now+30000);}
  if(focus&&inputGrant()!=null){var g=inputGrant();var window=Minecraft.getInstance().getWindow();pressure=org.lwjgl.glfw.GLFW.glfwGetMouseButton(window.handle(),g.input().pressureButton())==org.lwjgl.glfw.GLFW.GLFW_PRESS?1:0;ClientAvatarContactControl.pointer(g.actor().actor(),0,0,pressure,window.getGuiScale(),g.input().pointerGain(),g.input().guiScaleAware());}
  revoked.values().removeIf(expires->expires<=now);stopped.expire(now);if(revoked.size()>128){grants.clear();ClientAvatarContactControl.reset();quarantined=true;}telemetry();
 }
 public static void receive(byte[] payload){
  if(!ClientBridge.active())return;
  try{var message=AvatarContactWire.decode(payload);if(message instanceof AvatarContactWire.Set set)receiveGrant(set.epoch(),set.grant());else if(message instanceof AvatarContactWire.State state){if(state.epoch()==epoch){var p=state.snapshot();ClientAvatarContactControl.remote(state.token(),p.sequence(),p.x(),p.y(),p.pressureHeld());}}else if(message instanceof AvatarContactWire.Release release){if(release.epoch()==epoch)ClientAvatarContactControl.release(release.token());}else if(message instanceof AvatarContactWire.Stop stop)receiveStop(stop.epoch(),stop.token());}catch(IllegalArgumentException invalid){com.mojang.logging.LogUtils.getLogger().warn("Rejected contact grant: {}",invalid.getMessage());}
 }
 public static void telemetry(){
  if(!connected())return;long worldTick=Minecraft.getInstance().level.getGameTime();if(lastTelemetryTick!=Long.MIN_VALUE&&worldTick>=lastTelemetryTick&&worldTick-lastTelemetryTick<2)return;
  for(var g:grants.values()){if(!g.inputEnabled())continue;var s=ClientAvatarContactControl.sample(g.token(),sequence+1);if(s==null)continue;sequence++;lastTelemetryTick=worldTick;lastSent=ClientBridge.now();ClientBridge.send(new Wire.AvatarContactData(AvatarContactWire.encode(new AvatarContactWire.Intent(epoch,g.token(),sequence,s.frame(),s.x(),s.y(),s.weight(),s.pressureFade(),s.pressure(),ClientAvatarContactControl.held(g.token())))));}
 }
 public static boolean receiveGrant(long packetEpoch,AvatarContacts.Grant g){
  tick();if(quarantined||!supported()||!connected()||g.inputEnabled()&&(!focused()||!local(g.actor().actor()))||packetEpoch!=epoch||revoked.containsKey(g.token())||stopped.rejects(g.token(),grants.containsKey(g.token()),ClientBridge.now()))return false;
  var old=grants.get(g.token());if(old==null&&grants.size()>=16)return false;if(old!=null&&(old.inputEnabled()!=g.inputEnabled()||!old.scene().equals(g.scene())||!old.owner().equals(g.owner())||!old.actor().equals(g.actor())||!old.target().equals(g.target())||!old.input().equals(g.input())))return false;
  grants.put(g.token(),g);var p=g.point();
  var point=new ContactState.Point(p.bone(),p.mode(),p.face(),p.anchored(),p.anchorX(),p.anchorY(),p.anchorZ(),p.u(),p.v(),p.area(),p.radius(),p.depth(),p.reachLimit(),p.headProgram());
  boolean accepted=ClientAvatarContactControl.grant(new ClientAvatarContactControl.Grant(packetEpoch,g.owner().value(),g.token(),g.actor().actor(),g.target().actor(),g.actor().token(),g.actor().revision(),g.target().token(),g.target().revision(),g.revision(),g.leaseMillis(),g.range(),point,g.inputEnabled()));
  if(accepted&&old==null)ClientAvatarContactControl.seed(g.token(),g.snapshot().sequence(),g.snapshot().x(),g.snapshot().y(),g.snapshot().pressureHeld());else if(accepted&&!g.inputEnabled())ClientAvatarContactControl.remote(g.token(),g.snapshot().sequence(),g.snapshot().x(),g.snapshot().y(),g.snapshot().pressureHeld());
  if(!accepted){if(old==null)grants.remove(g.token());else grants.put(g.token(),old);}return accepted;
 }
 public static void receiveStop(long packetEpoch,UUID token){if(packetEpoch!=epoch)return;var g=grants.remove(token);if(g!=null)ClientAvatarContactControl.stop(g.owner().value(),token);stopped.stop(token,ClientBridge.now());}
 private static boolean local(UUID actor){var mc=Minecraft.getInstance();if(mc.player==null)return false;String name=mc.player.getGameProfile().name();var connection=mc.getConnection();var info=connection==null?null:connection.getPlayerInfoIgnoreCase(name);return PlayerVisualIdentity.matchesLocal(mc.player.getUUID(),name,info==null?null:info.getProfile().id(),actor);}
 private static AvatarContacts.Grant inputGrant(){for(var g:grants.values())if(g.inputEnabled())return g;return null;}
 /** Only the grant-configured button is contact pressure; no hardcoded mouse mapping. */
 public static boolean button(int button,int action){
  if(action!=0&&action!=1)return false;tick();if(inputGrant()==null||!connected()||!focused()||inputGrant().input().pressureButton()!=button)return false;
  pressure=action==1?1:0;return pointer(0,0);
 }
 public static boolean pointer(double dx,double dy){
  tick();if(!connected()||!focused())return false;
  for(var g:grants.values())if(g.inputEnabled()&&local(g.actor().actor()))return ClientAvatarContactControl.pointer(g.actor().actor(),dx,dy,pressure,Minecraft.getInstance().getWindow().getGuiScale(),g.input().pointerGain(),g.input().guiScaleAware());
  return false;
 }
 // Conservative read-only exclusion: retained grant blocks even if awaiting tick cleanup.
 static boolean relativeConflict(UUID a,UUID b){for(var g:grants.values())if(g.actor().actor().equals(a)||g.target().actor().equals(a)||g.actor().actor().equals(b)||g.target().actor().equals(b))return true;return false;}
}

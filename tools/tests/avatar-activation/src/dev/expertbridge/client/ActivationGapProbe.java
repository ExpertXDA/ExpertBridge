package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import pro.webhm.lovsplayer.paper.FreeTouchFixture;
/** Real registries/receivers/codecs/profile producer. Platform interfaces are native-free fixtures. */
public final class ActivationGapProbe {
 static int checks;static long nextEpoch;
 static void ok(boolean v,String s){checks++;if(!v)throw new AssertionError(s);}
 static final ActionId owner=new ActionId("fixture:session");
 static class Fixture {
  final long epoch=++nextEpoch;final UUID viewer=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID();
  final ServerAvatars server;final AbstractClientPlayer target=new AbstractClientPlayer();final LivingEntityRenderState state=new LivingEntityRenderState();
  Avatars.Binding nativeBinding,actorBinding,targetBinding;
  Fixture(){ClientBridge.currentEpoch=epoch;ClientAvatarFreeTouchInput.reset();ClientAvatars.reset();ClientBridge.sent.clear();ClientAvatarRuntime.generation=1;Minecraft.getInstance().level=new Minecraft.Level();
   server=new ServerAvatars(id->true,(id,bytes)->{var packet=Wire.decode(bytes);if(packet instanceof Wire.AvatarData data)ClientAvatars.receive(data.payload());},()->1000L);
   server.negotiate(viewer,epoch,ClientAvatars.SUPPORT);target.id=b;ClientAvatars.extract(target,state);
  }
  Avatars.Binding bind(UUID actor,Avatars.Profile profile){String hash=server.registerProfile(owner,profile);var binding=server.bind(viewer,actor,owner,hash,10000,new Avatars.Placement("minecraft:overworld",0,0,0,31,.9375f,true));
   for(var packet:List.copyOf(ClientBridge.sent))if(packet instanceof Wire.AvatarData data&&AvatarWire.decode(data.payload()) instanceof AvatarWire.Ready ready)server.ready(viewer,ready);ClientBridge.sent.clear();
   ok(server.bindingReady(viewer,binding.token()),"real installed Ready ACK");return binding;
  }
  void prepare(){nativeBinding=bind(b,FreeTouchFixture.profile("fixture/native",true));actorBinding=bind(a,FreeTouchFixture.profile("fixture/actor",true));targetBinding=bind(b,FreeTouchFixture.profile("fixture/target",false));}
  AvatarFreeTouches.Grant grant(AvatarFreeTouches.State state){return new AvatarFreeTouches.Grant(UUID.randomUUID(),UUID.randomUUID(),owner,new AvatarContacts.BindingRef(actorBinding),new AvatarContacts.BindingRef(targetBinding),1,10000,false,AvatarFreeTouches.Settings.DEFAULT,state);}
  boolean accept(AvatarFreeTouches.Grant grant,int version){return ClientAvatarFreeTouchInput.accept(epoch,grant,version);}
  void nativeSelected(){ok(ClientAvatars.binding(state).equals(nativeBinding),"native render-state selection");ok(ClientAvatars.profile(b).mode()==Avatars.Mode.NATIVE_APPEARANCE,"native UUID selection");ok(ClientAvatars.profile(target).mode()==Avatars.Mode.NATIVE_APPEARANCE,"native entity selection");}
  void targetSelected(){ok(ClientAvatars.binding(state).equals(targetBinding),"target render-state selection");ok(ClientAvatars.profile(b).mode()==Avatars.Mode.REPLACE,"target UUID selection");ok(ClientAvatars.profile(target).mode()==Avatars.Mode.REPLACE,"target entity selection");}
  boolean raw(){return ClientAvatars.contactBindingInWorld(targetBinding.token(),b,targetBinding.profileHash(),targetBinding.revision());}
 }
 public static void main(String[] args){
  Fixture f=new Fixture();f.prepare();ok(f.raw(),"prepared raw target ready in world");f.nativeSelected();
  ok(!ClientAvatarFreeTouchRender.interested(f.targetBinding),"no ordinary replacement before Grant");
  ok(ClientAvatars.reserveVisual(f.targetBinding.token()),"reserve alone succeeds");f.nativeSelected();
  var idle=f.grant(AvatarFreeTouches.State.IDLE);ok(f.accept(idle,2),"valid v2 Grant accepted using raw ready target");f.targetSelected();
  ok(ClientAvatarFreeTouchRender.interested(f.targetBinding)&&ClientAvatarFreeTouchRender.sample(f.targetBinding,1,100)==null,"idle Grant uses ordinary pose without reaction");
  ClientAvatarFreeTouchInput.reset();ok(f.raw(),"input reset leaves raw binding independently installed");f.nativeSelected();
  System.out.println("PRE_GRANT/RESERVE/RESET: raw ready remains true, visible native; accepted v2 idle Grant selects ordinary REPLACE");

  f=new Fixture();f.prepare();ok(f.accept(f.grant(AvatarFreeTouches.State.IDLE),1),"valid legacy Grant still accepted by legacy receiver");f.nativeSelected();
  System.out.println("LEGACY1: cannot activate marked target");

  f=new Fixture();for(int i=0;i<1025;i++)ClientAvatarFreeTouchInput.receive(FreeTouchWire.encode(new FreeTouchWire.Stop(f.epoch,UUID.randomUUID())));f.prepare();
  ok(!f.accept(f.grant(AvatarFreeTouches.State.IDLE),2),"actual epoch fence rejection");ok(f.raw(),"rejected Grant keeps raw ready storage");f.nativeSelected();
  System.out.println("GRANT_REJECTED_FENCE: visible native, raw ready storage retained");

  f=new Fixture();f.prepare();var active=new AvatarFreeTouches.State(1,1,7,1,0,true,0,0,0,0,0,0,0,0,0);var grant=f.grant(active);ok(f.accept(grant,2),"active v2 Grant");
  ClientAvatarFreeTouchRender.sample(f.targetBinding,1,100);ClientAvatarFreeTouchInput.receive(FreeTouchWire.encode(new FreeTouchWire.Release(f.epoch,grant.token())));
  boolean inactive=false,rebound=false;
  for(int frame=2;frame<75;frame++){ClientAvatarRuntime.generation=frame;ok(ClientAvatars.binding(f.state).equals(f.targetBinding),"unsampled released frame is provisionally eligible");var contribution=ClientAvatarFreeTouchRender.sample(f.targetBinding,frame,100+(frame-2)*.25);
   ok(ClientAvatars.binding(f.state).equals(contribution==null?f.nativeBinding:f.targetBinding),"sampled tail selects only active contribution");
   ok(f.raw(),"inactive tail preserves raw storage");if(contribution==null)inactive=true;else if(inactive)rebound=true;
  }
  ok(inactive&&rebound,"inactive-to-rebound source tail keeps history");ClientAvatarRuntime.generation=75;ok(ClientAvatarFreeTouchRender.sample(f.targetBinding,75,190.001)==null,"terminal tail expires");ok(!f.raw(),"terminal tail retires exact raw target");f.nativeSelected();
  System.out.println("TAIL: native while inactive, same slot rebounds, terminal retirement returns native");

  f=new Fixture();f.prepare();grant=f.grant(active);ok(f.accept(grant,2),"old session accepted");var old=f.targetBinding;
  f.targetBinding=f.bind(f.b,FreeTouchFixture.profile("fixture/next",false));ok(ClientAvatarFreeTouchRender.interested(f.b),"old actor-only interest still exists before next tick");f.nativeSelected();
  ok(f.raw(),"new binding raw ready");ok(!ClientAvatarFreeTouchRender.activates(f.targetBinding),"new token cannot borrow old slot");
  ok(f.accept(f.grant(AvatarFreeTouches.State.IDLE),2),"new exact target accepted");f.targetSelected();
  ok(!ClientAvatars.contactBinding(old.token(),f.b,old.profileHash(),old.revision()),"old binding retired, no cross-session alias");
  Minecraft.getInstance().level=new Minecraft.Level();ClientAvatarFreeTouchInput.tick();f.nativeSelected();ok(!f.raw(),"world change retires target authority");
  System.out.println("NEW_SESSION/WORLD: new binding waits for its own Grant; world replacement falls back native");

  f=new Fixture();f.nativeBinding=f.bind(f.b,FreeTouchFixture.profile("fixture/native",true));
  f.targetBinding=f.bind(f.b,FreeTouchFixture.immediate("fixture/immediate"));f.targetSelected();
  ok(!ClientAvatars.profile(f.state).humanoid().parameters().containsKey(Avatars.Parameter.REPLACEMENT_ACTIVATION),"ordinary profile omits marker");
  var empty=AvatarScalarAdapter.compose(List.of());var rest=AuthoredPoseCoordinates.resolve(empty.bones(),0,1,false,false);
  ok(empty.bones().isEmpty()&&empty.channels().isEmpty()&&rest.size()==1&&rest.containsKey("root"),"existing immediate authored rest route unchanged");
  System.out.println("IMMEDIATE: ordinary unmarked scene/profile selection unchanged");
  f=new Fixture();f.actorBinding=f.bind(f.a,FreeTouchFixture.profile("fixture/actor",true));f.targetBinding=f.bind(f.b,FreeTouchFixture.profile("fixture/target",false));
  ok(f.raw(),"unbacked marked profile is still raw ready");ok(ClientAvatars.binding(f.state)==null&&ClientAvatars.profile(f.b)==null&&ClientAvatars.profile(f.target)==null,"no native profile means unchanged vanilla fallback");
  ok(f.accept(f.grant(AvatarFreeTouches.State.IDLE),2),"unbacked target can activate after Grant");f.targetSelected();ClientAvatarFreeTouchInput.reset();ok(ClientAvatars.binding(f.state)==null,"input reset restores vanilla when no native profile exists");
  System.out.println("NO_NATIVE_PROFILE: prepared/rejected target leaves vanilla route eligible");
  for(boolean released:new boolean[]{false,true}){
   f=new Fixture();f.prepare();grant=f.grant(active);ok(f.accept(grant,2),"takeover prior target Grant accepted");var oldTarget=f.targetBinding;
   ok(ClientAvatarFreeTouchRender.sample(oldTarget,1,100)!=null,"old target has cached contribution");
   if(released)ClientAvatarFreeTouchInput.receive(FreeTouchWire.encode(new FreeTouchWire.Release(f.epoch,grant.token())));
   f.targetBinding=f.bind(f.b,FreeTouchFixture.immediate("fixture/unmarked_takeover"));f.targetSelected();
   ok(!ClientAvatars.contactBinding(oldTarget.token(),f.b,oldTarget.profileHash(),oldTarget.revision()),"old target raw binding removed by exact Bind takeover");
   ok(ClientAvatarFreeTouchRender.interested(f.b),"old slot still exists before input tick");
   ok(!ClientAvatarFreeTouchRender.interested(f.targetBinding),"same-frame new target cannot borrow ordinary pose");
   ok(ClientAvatarFreeTouchRender.sample(f.targetBinding,1,100.25)==null,"same-frame new target cannot borrow cached reaction");
   ok(ClientAvatarFreeTouchRender.sample(oldTarget,1,100.25)!=null,"mismatch did not sample or clear old cached frame");
  }
  f=new Fixture();f.prepare();ok(f.accept(f.grant(active),2),"takeover prior initiator Grant accepted");
  ok(ClientAvatarFreeTouchRender.interested(f.actorBinding),"exact active initiator retains ordinary pose");
  var takeover=f.bind(f.a,FreeTouchFixture.immediate("fixture/initiator_takeover"));
  var initiatingEntity=new AbstractClientPlayer();initiatingEntity.id=f.a;var initiatingState=new LivingEntityRenderState();ClientAvatars.extract(initiatingEntity,initiatingState);
  ok(ClientAvatars.binding(initiatingState).equals(takeover),"new unmarked initiator replacement actually selected");
  ok(ClientAvatarFreeTouchRender.interested(f.a),"old initiator actor interest exists before input tick");
  ok(!ClientAvatarFreeTouchRender.interested(takeover)&&ClientAvatarFreeTouchRender.sample(takeover,1,100.25)==null,"same-frame initiator takeover cannot borrow ordinary pose or reaction");
  System.out.println("UNMARKED_TAKEOVER: target active/released and initiator reject old slot in same frame before any input tick");
  System.out.println("PASS "+checks+" focused assertions. No actual Minecraft/native/graphics/audio/socket runtime; no pixels claimed.");
 }
}

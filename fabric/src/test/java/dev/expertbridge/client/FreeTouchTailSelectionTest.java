package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.core.*;import java.util.*;import java.lang.reflect.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
/** Executes the real visual registry; no Minecraft instance or render backend is created. */
class FreeTouchTailSelectionTest {
 static Avatars.Profile profile(String name,Avatars.Mode mode){return new Avatars.Profile(name,mode,Set.of(),List.of(),new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1));}
 @Test void actualStopOverflowDoesNotReviveBindingOrBreakAnother()throws Exception{
  Field allowed=ClientBridge.class.getDeclaredField("allowed");allowed.setAccessible(true);boolean before=allowed.getBoolean(null);var state=ClientBridge.state;
  Method asset=ClientAvatars.class.getDeclaredMethod("asset",AvatarWire.Asset.class);asset.setAccessible(true);Method bind=ClientAvatars.class.getDeclaredMethod("bind",AvatarWire.Bind.class);bind.setAccessible(true);
  try{
   ClientAvatars.reset();allowed.setBoolean(null,true);ClientBridge.state=ClientState.ACTIVE;long epoch=ClientBridge.epoch();var p=profile("overflow",Avatars.Mode.REPLACE);byte[] data=AvatarProfiles.encode(p);String hash=AvatarProfiles.hash(data);asset.invoke(null,new AvatarWire.Asset(epoch,hash,data.length,0,data));
   var place=new Avatars.Placement("test:world",0,0,0,0,.9375f);UUID actor=UUID.randomUUID(),other=UUID.randomUUID();var a=new Avatars.Binding(UUID.randomUUID(),actor,hash,1,place);var b=new Avatars.Binding(UUID.randomUUID(),other,hash,1,place);
   bind.invoke(null,new AvatarWire.Bind(epoch,a,10000));bind.invoke(null,new AvatarWire.Bind(epoch,b,10000));assertTrue(ClientAvatars.contactBinding(a.token(),actor,hash,1));assertTrue(ClientAvatars.contactBinding(b.token(),other,hash,1));
   for(int i=0;i<128;i++)ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Stop(epoch,UUID.randomUUID())));
   ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Stop(epoch,a.token())));bind.invoke(null,new AvatarWire.Bind(epoch,new Avatars.Binding(a.token(),actor,hash,2,place),10000));
   assertFalse(ClientAvatars.contactBinding(a.token(),actor,hash,1));assertTrue(ClientAvatars.contactBinding(b.token(),other,hash,1));
   bind.invoke(null,new AvatarWire.Bind(epoch,new Avatars.Binding(b.token(),other,hash,2,place),10000));assertTrue(ClientAvatars.contactBinding(b.token(),other,hash,2));
  }finally{ClientAvatars.reset();allowed.setBoolean(null,before);ClientBridge.state=state;}
 }
 @Test void inactiveIntervalsRestoreNativeSelectionAndFeaturesWithoutErasingRebound()throws Exception{
  Field allowed=ClientBridge.class.getDeclaredField("allowed");allowed.setAccessible(true);boolean before=allowed.getBoolean(null);var state=ClientBridge.state;
  Field generation=ClientAvatarRuntime.class.getDeclaredField("frame");generation.setAccessible(true);
  Method asset=ClientAvatars.class.getDeclaredMethod("asset",AvatarWire.Asset.class);asset.setAccessible(true);Method bind=ClientAvatars.class.getDeclaredMethod("bind",AvatarWire.Bind.class);bind.setAccessible(true);
  try{ClientAvatarFreeTouchRender.reset();ClientAvatars.reset();allowed.setBoolean(null,true);ClientBridge.state=ClientState.ACTIVE;
   UUID actor=UUID.randomUUID();var nativeProfile=profile("tail-native",Avatars.Mode.NATIVE_APPEARANCE);var foreground=profile("tail-foreground",Avatars.Mode.REPLACE);var profiles=List.of(nativeProfile,foreground);var hashes=new ArrayList<String>();
   for(var p:profiles){var data=AvatarProfiles.encode(p);String hash=AvatarProfiles.hash(data);hashes.add(hash);asset.invoke(null,new AvatarWire.Asset(0,hash,data.length,0,data));}
   var placement=new Avatars.Placement("test:world",0,0,0,0,.9375f);var nativeBinding=new Avatars.Binding(UUID.randomUUID(),actor,hashes.get(0),1,placement);var replacement=new Avatars.Binding(UUID.randomUUID(),actor,hashes.get(1),1,placement);
   bind.invoke(null,new AvatarWire.Bind(0,nativeBinding,10000));bind.invoke(null,new AvatarWire.Bind(0,replacement,10000));
   UUID token=UUID.randomUUID();var source=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var target=new AvatarContacts.BindingRef(replacement);var g=new AvatarFreeTouches.Grant(token,UUID.randomUUID(),new ActionId("test:tail"),source,target,1,10000,false,AvatarFreeTouches.Settings.DEFAULT,new AvatarFreeTouches.State(1,1,7,1,0,true,0,0,0,0,0,0,0,0,0).withProgram(ReactionTestPrograms.PULSE));
   ClientAvatarFreeTouchRender.accept(g,100);generation.setLong(null,1);ClientAvatarFreeTouchRender.sample(actor,1,100);ClientAvatarFreeTouchRender.release(token,100,()->ClientAvatars.retireVisual(target.token()));boolean nativeSeen=false,rebound=false;
   for(int frame=2;frame<70;frame++){generation.setLong(null,frame);var contribution=ClientAvatarFreeTouchRender.sample(actor,frame,100+(frame-2)*.25);assertEquals(contribution==null?Avatars.Mode.NATIVE_APPEARANCE:Avatars.Mode.REPLACE,ClientAvatars.profile(actor).mode());assertTrue(ClientAvatars.contactBinding(target.token(),actor,target.hash(),1),"visual fallback must not revoke original binding");if(contribution==null)nativeSeen=true;else if(nativeSeen)rebound=true;}
   assertTrue(nativeSeen);assertTrue(rebound);ClientAvatarFreeTouchRender.tick(191,g0->true);assertEquals(Avatars.Mode.NATIVE_APPEARANCE,ClientAvatars.profile(actor).mode());assertFalse(ClientAvatars.contactBinding(target.token(),actor,target.hash(),1));
  }finally{ClientAvatarFreeTouchRender.reset();ClientAvatars.reset();allowed.setBoolean(null,before);ClientBridge.state=state;}
 }
 @Test void epochLongExactTargetFenceSurvivesGenericTombstoneExpiryAndBudgetExhaustion()throws Exception{
  Field allowed=ClientBridge.class.getDeclaredField("allowed");allowed.setAccessible(true);boolean before=allowed.getBoolean(null);var state=ClientBridge.state;
  Field epoch=ClientBridge.class.getDeclaredField("epoch");epoch.setAccessible(true);long beforeEpoch=epoch.getLong(null);
  Method asset=ClientAvatars.class.getDeclaredMethod("asset",AvatarWire.Asset.class);asset.setAccessible(true);Method bind=ClientAvatars.class.getDeclaredMethod("bind",AvatarWire.Bind.class);bind.setAccessible(true);Field stopped=ClientAvatars.class.getDeclaredField("stopped");stopped.setAccessible(true);
   try{ClientAvatarFreeTouchRender.reset();ClientAvatars.reset();allowed.setBoolean(null,true);ClientBridge.state=ClientState.ACTIVE;var profile=profile("fence",Avatars.Mode.REPLACE);byte[] data=AvatarProfiles.encode(profile);String hash=AvatarProfiles.hash(data);asset.invoke(null,new AvatarWire.Asset(0,hash,data.length,0,data));UUID actor=UUID.randomUUID(),token=UUID.randomUUID();var binding=new Avatars.Binding(token,actor,hash,1,new Avatars.Placement("test:world",0,0,0,0,.9375f));bind.invoke(null,new AvatarWire.Bind(0,binding,10000));assertTrue(ClientAvatars.reserveVisual(token));ClientAvatars.retireVisual(token);((StoppedTokenFence)stopped.get(null)).clear();bind.invoke(null,new AvatarWire.Bind(0,new Avatars.Binding(token,actor,hash,2,binding.placement()),10000));assertFalse(ClientAvatars.contactBinding(token,actor,hash,1));assertFalse(ClientAvatars.reserveVisual(token));for(int i=1;i<1024;i++)assertTrue(ClientAvatars.reserveVisual(UUID.randomUUID()));assertFalse(ClientAvatars.reserveVisual(UUID.randomUUID()));assertFalse(ClientAvatars.reserveVisual(token));ClientAvatars.reset();assertFalse(ClientAvatars.reserveVisual(token),"same-epoch reset keeps fence");epoch.setLong(null,beforeEpoch+1);ClientAvatars.reset();assertTrue(ClientAvatars.reserveVisual(token),"new epoch reset alone removes fence");
  }finally{ClientAvatarFreeTouchRender.reset();epoch.setLong(null,beforeEpoch+2);ClientAvatars.reset();epoch.setLong(null,beforeEpoch);ClientAvatars.reset();allowed.setBoolean(null,before);ClientBridge.state=state;}
 }

}

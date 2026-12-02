package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual server service; no game, native renderer or network execution. */
class FreeTouchWithdrawalTest {
 static final UUID A=new UUID(1,1),B=new UUID(2,2),O=new UUID(3,3),SCENE=new UUID(4,4);
 static final ActionId OWNER=new ActionId("test:withdrawal");
 static final AvatarContacts.BindingRef ACTOR=new AvatarContacts.BindingRef(new UUID(5,5),A,"a".repeat(64),1),TARGET=new AvatarContacts.BindingRef(new UUID(6,6),B,"b".repeat(64),1);
 static final class Fixture {
  long now;boolean authorized=true,ready=true;final List<FreeTouchWire.Message> sent=new ArrayList<>();final List<AvatarFreeTouches.Input> events=new ArrayList<>();
  final List<RuntimeException> errors=new ArrayList<>();
  final ServerAvatarFreeTouches service=new ServerAvatarFreeTouches(v->true,(v,p)->sent.add(FreeTouchWire.decode(((Wire.FreeTouchData)Wire.decode(p)).payload())),()->now,errors::add,(v,t,a,o,h,r)->ready);
  Fixture(){service.onInput(OWNER,events::add);}
  UUID start(UUID viewer,int version){service.negotiate(viewer,7,version);return service.start(viewer,OWNER,SCENE,ACTOR,TARGET,viewer.equals(A),AvatarFreeTouches.Settings.DEFAULT,AvatarFreeTouches.State.IDLE,10000,()->authorized);}
  void input(UUID viewer,UUID token,long epoch,long seq,AvatarFreeTouches.Kind kind){service.receive(viewer,new FreeTouchWire.Input(epoch,token,seq,kind,0));}
 }
 @Test void bothParticipantsWithdrawEvenIdleAndOldWhileObserversNeverCan(){for(UUID viewer:List.of(A,B,O)){Fixture f=new Fixture();UUID token=f.start(viewer,AvatarFreeTouches.VERSION);f.now=9999;f.input(viewer,token,7,1,AvatarFreeTouches.Kind.STOP);assertEquals(viewer.equals(O)?0:1,f.events.size());if(!viewer.equals(O)){assertEquals(AvatarFreeTouches.Kind.STOP,f.events.getFirst().kind());assertFalse(f.service.update(viewer,token,AvatarFreeTouches.State.IDLE,10000));f.input(viewer,token,7,2,AvatarFreeTouches.Kind.PRESS);f.input(viewer,token,7,3,AvatarFreeTouches.Kind.STOP);assertEquals(1,f.events.size());f.service.release(viewer,token);assertEquals(new FreeTouchWire.Release(7,token),f.sent.getLast());}}}
 @Test void oldVersionsCannotStartAndCurrentParticipantCanWithdraw(){for(int version:new int[]{1,2}){Fixture f=new Fixture();assertThrows(IllegalStateException.class,()->f.start(A,version));assertFalse(f.service.supported(A));assertTrue(f.sent.isEmpty());}Fixture f=new Fixture();UUID token=f.start(A,AvatarFreeTouches.VERSION);f.input(A,token,7,1,AvatarFreeTouches.Kind.PRESS);assertEquals(1,f.events.size());f.input(A,token,7,2,AvatarFreeTouches.Kind.STOP);assertEquals(2,f.events.size());assertFalse(f.service.update(A,token,AvatarFreeTouches.State.IDLE,10000));}
 @Test void recipientCannotSendOrdinaryInputButCanStop(){Fixture f=new Fixture();UUID token=f.start(B,AvatarFreeTouches.VERSION);for(var kind:List.of(AvatarFreeTouches.Kind.RELEASE,AvatarFreeTouches.Kind.PRESS,AvatarFreeTouches.Kind.HELD,AvatarFreeTouches.Kind.MODE))f.input(B,token,7,1,kind);assertTrue(f.events.isEmpty());f.input(B,token,7,1,AvatarFreeTouches.Kind.STOP);assertEquals(1,f.events.size());}
 @Test void wrongViewerTokenEpochAndStaleSequenceNeverWithdraw(){Fixture f=new Fixture();UUID token=f.start(A,AvatarFreeTouches.VERSION);f.input(B,token,7,1,AvatarFreeTouches.Kind.STOP);f.input(A,UUID.randomUUID(),7,1,AvatarFreeTouches.Kind.STOP);f.input(A,token,6,1,AvatarFreeTouches.Kind.STOP);assertTrue(f.events.isEmpty());f.input(A,token,7,2,AvatarFreeTouches.Kind.HELD);f.input(A,token,7,1,AvatarFreeTouches.Kind.STOP);assertEquals(1,f.events.size());f.input(A,token,7,3,AvatarFreeTouches.Kind.STOP);assertEquals(2,f.events.size());}
 @Test void saturatedOrdinaryInputCannotBlockWithdrawal(){Fixture f=new Fixture();UUID token=f.start(A,AvatarFreeTouches.VERSION);for(int i=1;i<=50;i++)f.input(A,token,7,i,AvatarFreeTouches.Kind.HELD);assertEquals(40,f.events.size());f.input(A,token,7,51,AvatarFreeTouches.Kind.STOP);assertEquals(41,f.events.size());f.input(A,token,7,51,AvatarFreeTouches.Kind.STOP);assertEquals(41,f.events.size());}
 @Test void failedOwnerCallbackCannotRenewAndEventuallyHardExpires(){Fixture f=new Fixture();UUID token=f.start(B,AvatarFreeTouches.VERSION);f.service.onInput(OWNER,input->{throw new IllegalStateException("owner unavailable");});f.input(B,token,7,1,AvatarFreeTouches.Kind.STOP);assertEquals(1,f.errors.size());assertFalse(f.service.update(B,token,AvatarFreeTouches.State.IDLE,10000));f.now=10000;f.service.tick();assertEquals(new FreeTouchWire.Stop(7,token),f.sent.getLast());f.input(B,token,7,1,AvatarFreeTouches.Kind.STOP);assertEquals(1,f.events.size());}
 @Test void reconnectDowngradeBindingAndConsentLossNeverResurrect(){for(int path=0;path<4;path++){Fixture f=new Fixture();UUID token=f.start(B,AvatarFreeTouches.VERSION);switch(path){case 0->f.service.negotiate(B,8,AvatarFreeTouches.VERSION);case 1->f.service.negotiate(B,7,1);case 2->f.ready=false;case 3->f.authorized=false;}f.input(B,token,7,1,AvatarFreeTouches.Kind.STOP);assertTrue(f.events.isEmpty());assertFalse(f.service.update(B,token,AvatarFreeTouches.State.IDLE,10000));}}
 @Test void currentSetAndStopRoundTrip(){Fixture f=new Fixture();f.start(A,AvatarFreeTouches.VERSION);var set=(FreeTouchWire.Set)f.sent.getLast();assertEquals(8,FreeTouchWire.encode(set)[0]);assertEquals(set,FreeTouchWire.decode(FreeTouchWire.encode(set)));var stop=new FreeTouchWire.Input(7,set.grant().token(),1,AvatarFreeTouches.Kind.STOP,0);assertEquals(stop,FreeTouchWire.decode(FreeTouchWire.encode(stop)));assertThrows(IllegalArgumentException.class,()->new FreeTouchWire.Input(7,set.grant().token(),1,AvatarFreeTouches.Kind.STOP,1));}
}

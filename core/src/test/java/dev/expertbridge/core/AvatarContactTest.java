package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
class AvatarContactTest {
 long now;boolean active=true,ready=true,consent=true;UUID viewer=UUID.randomUUID(),target=UUID.randomUUID(),scene=UUID.randomUUID();ActionId owner=new ActionId("test:contact");
 AvatarContacts.BindingRef actor=new AvatarContacts.BindingRef(UUID.randomUUID(),viewer,"a".repeat(64),1),other=new AvatarContacts.BindingRef(UUID.randomUUID(),target,"b".repeat(64),1);
 AvatarContacts.Point point=new AvatarContacts.Point("chest",0,0,false,0,0,0,.5f,.5f,12,1,.2f,90);
 List<AvatarContactWire.Message> sent=new ArrayList<>();List<AvatarContacts.Intent> received=new ArrayList<>();List<RuntimeException> errors=new ArrayList<>();
 ServerAvatarContacts service=new ServerAvatarContacts(p->active,(p,b)->sent.add(AvatarContactWire.decode(((Wire.AvatarContactData)Wire.decode(b)).payload())),()->now,errors::add,(v,t,a,o,h,r)->ready&&o.equals(owner)&&((t.equals(actor.token())&&a.equals(viewer)&&h.equals(actor.hash()))||(t.equals(other.token())&&a.equals(target)&&h.equals(other.hash())))&&r<=1);
 UUID start(){service.negotiate(viewer,7,AvatarContacts.VERSION);return service.start(viewer,owner,scene,actor,other,point,3,1000,()->consent);}
 AvatarContactWire.Intent input(UUID token,long seq,long frame){return new AvatarContactWire.Intent(7,token,seq,frame,.2f,-.3f,1,.7f,.1f);}
 @Test void codecAndDefensiveEnvelope(){
  var grant=new AvatarContacts.Grant(UUID.randomUUID(),scene,owner,actor,other,2,1000,3,point);
  for(var message:List.of(new AvatarContactWire.Features(7,1),new AvatarContactWire.Set(7,grant),new AvatarContactWire.Stop(7,grant.token()),input(grant.token(),1,2)))assertEquals(message,AvatarContactWire.decode(AvatarContactWire.encode(message)));
  byte[] data=AvatarContactWire.encode(new AvatarContactWire.Set(7,grant));var p=new Wire.AvatarContactData(data);byte first=data[0];data[0]=99;assertEquals(first,p.payload()[0]);byte[] exposed=p.payload();exposed[0]=90;assertEquals(first,p.payload()[0]);assertArrayEquals(p.payload(),((Wire.AvatarContactData)Wire.decode(Wire.encode(p))).payload());
  assertThrows(IllegalArgumentException.class,()->AvatarContactWire.decode(Arrays.copyOf(data,1025)));assertThrows(IllegalArgumentException.class,()->AvatarContactWire.decode(new byte[0]));
  byte[] valid=AvatarContactWire.encode(new AvatarContactWire.Features(7,1));assertThrows(IllegalArgumentException.class,()->AvatarContactWire.decode(Arrays.copyOf(valid,valid.length+1)));
 }
 @Test void invalidNumericAndIdentityBounds(){
  assertThrows(IllegalArgumentException.class,()->new AvatarContacts.Point("unknown",0,0,false,0,0,0,0,0,12,1,0,90));
  assertThrows(IllegalArgumentException.class,()->new AvatarContacts.Point("chest",0,0,false,Float.NaN,0,0,0,0,12,1,0,90));
  assertThrows(IllegalArgumentException.class,()->new AvatarContactWire.Intent(7,scene,0,0,0,0,1,1,1));
  assertThrows(IllegalArgumentException.class,()->new AvatarContactWire.Intent(7,scene,1,0,0,0,1,1,1.01f));
  assertThrows(IllegalArgumentException.class,()->new AvatarContacts.Grant(scene,scene,owner,actor,actor,1,1000,3,point));
  assertThrows(IllegalArgumentException.class,()->new AvatarContacts.Grant(scene,scene,owner,actor,other,1,10001,3,point));
 }
 @Test void requiresConsentOwnershipReadyAndLocalActor(){
  assertThrows(IllegalStateException.class,()->service.start(viewer,owner,scene,actor,other,point,3,1000,()->true));service.negotiate(viewer,7,AvatarContacts.VERSION);
  consent=false;assertThrows(IllegalStateException.class,()->service.start(viewer,owner,scene,actor,other,point,3,1000,()->consent));consent=true;
  ready=false;assertThrows(IllegalStateException.class,()->service.start(viewer,owner,scene,actor,other,point,3,1000,()->consent));ready=true;
  assertThrows(IllegalArgumentException.class,()->service.start(target,owner,scene,actor,other,point,3,1000,()->true));
  assertThrows(IllegalStateException.class,()->service.start(viewer,new ActionId("other:contact"),scene,actor,other,point,3,1000,()->true));assertTrue(sent.isEmpty());
 }
 @Test void epochTokenSequenceFrameAndRateGuards(){
  UUID token=start();service.onIntent(owner,received::add);
  service.receive(viewer,new AvatarContactWire.Intent(6,token,1,2,0,0,1,1,0));service.receive(viewer,input(UUID.randomUUID(),1,2));assertTrue(received.isEmpty());
  service.receive(viewer,input(token,1,2));service.receive(viewer,input(token,1,2));service.receive(viewer,input(token,2,1));assertEquals(1,received.size());
  for(int i=2;i<=80;i++)service.receive(viewer,input(token,i,2));assertEquals(40,received.size());now=999;service.receive(viewer,input(token,81,3));assertEquals(40,received.size());
  assertTrue(service.update(viewer,token,point,1000));now=1000;service.receive(viewer,input(token,82,4));assertEquals(41,received.size());assertEquals(scene,received.getFirst().scene());assertEquals(owner,received.getFirst().owner());
 }
 @Test void revocationExpiryAndNoResurrection(){
  UUID token=start();service.onIntent(owner,received::add);consent=false;service.receive(viewer,input(token,1,1));assertTrue(received.isEmpty());assertInstanceOf(AvatarContactWire.Stop.class,sent.getLast());consent=true;assertFalse(service.update(viewer,token,point,1000));
  token=start();now=1000;assertFalse(service.update(viewer,token,point,1000));assertInstanceOf(AvatarContactWire.Stop.class,sent.getLast());
  now=2000;token=start();ready=false;service.tick();assertInstanceOf(AvatarContactWire.Stop.class,sent.getLast());ready=true;assertFalse(service.update(viewer,token,point,1000));
 }
 @Test void replacementOwnerScopeAndListeners(){
  UUID first=start();List<AvatarContacts.Intent> wrong=new ArrayList<>();service.onIntent(new ActionId("other:contact"),wrong::add);var subscription=service.onIntent(owner,received::add);
  assertThrows(IllegalStateException.class,()->service.start(viewer,new ActionId("other:contact"),scene,actor,other,point,3,1000,()->true));
  UUID second=service.start(viewer,owner,scene,actor,other,point,3,1000,()->true);assertNotEquals(first,second);assertInstanceOf(AvatarContactWire.Stop.class,sent.get(1));service.receive(viewer,input(first,1,1));assertTrue(received.isEmpty());
  service.stopOwner(new ActionId("other:contact"));service.receive(viewer,input(second,1,1));assertEquals(1,received.size());assertTrue(wrong.isEmpty());subscription.close();service.receive(viewer,input(second,2,2));assertEquals(1,received.size());service.stopOwner(owner);assertFalse(service.update(viewer,second,point,1000));
 }
 @Test void renegotiationDisconnectAndCallbackFailure(){
  UUID token=start();service.negotiate(viewer,8,AvatarContacts.VERSION);assertFalse(service.update(viewer,token,point,1000));service.disconnect(viewer);assertFalse(service.supported(viewer));
  service.negotiate(viewer,9,AvatarContacts.VERSION);assertThrows(IllegalStateException.class,()->service.start(viewer,owner,scene,actor,other,point,3,1000,()->{throw new IllegalStateException("authorization failed");}));assertEquals(1,errors.size());
  token=start();active=false;service.tick();assertInstanceOf(AvatarContactWire.Stop.class,sent.getLast());
 }
 @Test void threadConfinement()throws InterruptedException{
  AtomicReference<Throwable> failure=new AtomicReference<>();Thread t=new Thread(()->{try{service.supported(viewer);}catch(Throwable e){failure.set(e);}});t.start();t.join();assertInstanceOf(IllegalStateException.class,failure.get());
 }
 @Test void v2NegotiationPolicyAndRawPressure(){
  service.negotiate(viewer,7,1);assertFalse(service.supported(viewer));service.negotiate(viewer,7,AvatarContacts.VERSION);assertTrue(service.supported(viewer));
  var policy=new AvatarContacts.InputPolicy(0,true,.012);UUID token=service.start(viewer,owner,scene,actor,other,point,policy,3,1000,()->consent);
  assertEquals(policy,((AvatarContactWire.Set)sent.getLast()).grant().input());service.onIntent(owner,received::add);service.receive(viewer,new AvatarContactWire.Intent(7,token,1,1,0,0,.1f,1,.001f,2));assertEquals(2,received.getFirst().heldFlags());
  assertThrows(IllegalArgumentException.class,()->new AvatarContactWire.Intent(7,token,2,1,0,0,1,1,0,1));
 }
 @Test void gracefulReleasePreservesAuthorityThenExpires(){
  UUID token=start();now=900;assertTrue(service.release(viewer,token));assertInstanceOf(AvatarContactWire.Release.class,sent.getLast());assertEquals(sent.getLast(),AvatarContactWire.decode(AvatarContactWire.encode(sent.getLast())));assertFalse(service.release(viewer,token));assertFalse(service.update(viewer,token,point,1000));
  now=1200;service.tick();assertInstanceOf(AvatarContactWire.Release.class,sent.getLast());consent=false;service.tick();assertInstanceOf(AvatarContactWire.Stop.class,sent.getLast());
 }

 @Test void v3ReadOnlyObserverAndAuthoritativeState(){
  UUID observer=UUID.randomUUID();service.negotiate(observer,9,2);assertFalse(service.supported(observer));service.negotiate(observer,9,AvatarContacts.VERSION);assertTrue(service.supported(observer));
  var initial=new AvatarContacts.Snapshot(4,.7f,-.2f,true);UUID token=service.observe(observer,owner,scene,actor,other,point,AvatarContacts.InputPolicy.SOURCE,initial,3,1000,()->consent);
  var grant=((AvatarContactWire.Set)sent.getLast()).grant();assertFalse(grant.inputEnabled());assertEquals(initial,grant.snapshot());assertEquals(sent.getLast(),AvatarContactWire.decode(AvatarContactWire.encode(sent.getLast())));
  service.onIntent(owner,received::add);service.receive(observer,new AvatarContactWire.Intent(9,token,1,1,0,0,1,1,0,2));assertTrue(received.isEmpty());
  assertFalse(service.state(observer,token,new AvatarContacts.Snapshot(4,0,0,false)));assertTrue(service.state(observer,token,new AvatarContacts.Snapshot(5,0,0,false)));assertInstanceOf(AvatarContactWire.State.class,sent.getLast());assertEquals(sent.getLast(),AvatarContactWire.decode(AvatarContactWire.encode(sent.getLast())));
  assertTrue(service.release(observer,token));assertFalse(service.state(observer,token,new AvatarContacts.Snapshot(6,0,0,false)));consent=false;service.tick();assertInstanceOf(AvatarContactWire.Stop.class,sent.getLast());
 }

 @Test void multipleObserversStayTokenViewerAndOwnerIsolated(){
  List<AvatarContactWire.Message> packets=new ArrayList<>();var multi=new ServerAvatarContacts(v->true,(v,b)->packets.add(AvatarContactWire.decode(((Wire.AvatarContactData)Wire.decode(b)).payload())),()->now,errors::add,(v,t,a,o,h,r)->true);
  UUID observer=UUID.randomUUID();multi.negotiate(observer,1,AvatarContacts.VERSION);List<UUID> tokens=new ArrayList<>();
  for(int i=0;i<16;i++){var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);tokens.add(multi.observe(observer,new ActionId("owner:s"+i),UUID.randomUUID(),a,b,point,AvatarContacts.InputPolicy.SOURCE,new AvatarContacts.Snapshot(0,0,0,false),3,1000,()->true));}
  assertEquals(16,packets.size());assertThrows(IllegalStateException.class,()->multi.observe(observer,owner,scene,new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1),new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1),point,AvatarContacts.InputPolicy.SOURCE,AvatarContacts.Snapshot.ZERO,3,1000,()->true));assertFalse(multi.update(UUID.randomUUID(),tokens.getFirst(),point,1000));multi.stopOwner(new ActionId("owner:s0"));assertFalse(multi.update(observer,tokens.getFirst(),point,1000));for(int i=1;i<16;i++)assertTrue(multi.state(observer,tokens.get(i),new AvatarContacts.Snapshot(1,.5f,0,true)));
  multi.disconnect(observer);for(UUID token:tokens)assertFalse(multi.release(observer,token));
 }

}

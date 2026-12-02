package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeerStartFailureTest {
 private final UUID viewer=UUID.randomUUID();
 private final ActionId owner=new ActionId("test:peer");
 private final AvatarContacts.BindingRef a=ref(),b=ref();
 private static AvatarContacts.BindingRef ref(){return new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);}
 private UUID start(ServerAvatarConstraints service){var p=new AvatarConstraints.Point(0,0,0);return PeerProgramFixture.start(service,viewer,owner,UUID.randomUUID(),a,b,p,0,new AvatarConstraints.State(0,0,0,0,p),1000,()->true);}

 @Test void failedInitialSendReleasesOwnershipAndAttemptsStop(){
  RuntimeException failure=new RuntimeException("send failed");boolean[] fail={true};int[] stops={0};
  var service=new ServerAvatarConstraints(v->true,(v,data)->{var packet=Wire.decode(data);if(!(packet instanceof Wire.AvatarConstraintData constraint))return;var m=AvatarConstraintWire.decode(constraint.payload());if(m instanceof AvatarConstraintWire.ProgramSet && fail[0])throw failure;if(m instanceof AvatarConstraintWire.Stop)stops[0]++;},()->0,e->{throw e;},(v,t,id,o,h,r)->true);
  PeerProgramFixture.negotiate(service,viewer,7);assertSame(failure,assertThrows(RuntimeException.class,()->start(service)));assertEquals(1,stops[0]);
  fail[0]=false;assertNotNull(start(service),"failed delivery must not retain either actor");
 }

 @Test void reentrantStopDuringInitialSendDoesNotReturnDeadToken(){
  ServerAvatarConstraints[] ref=new ServerAvatarConstraints[1];boolean[] cancel={true};
  ref[0]=new ServerAvatarConstraints(v->true,(v,data)->{var packet=Wire.decode(data);if(!(packet instanceof Wire.AvatarConstraintData constraint))return;var m=AvatarConstraintWire.decode(constraint.payload());if(cancel[0]&&m instanceof AvatarConstraintWire.ProgramSet set){cancel[0]=false;ref[0].stop(viewer,set.grant().token());}},()->0,e->{throw e;},(v,t,id,o,h,r)->true);
  PeerProgramFixture.negotiate(ref[0],viewer,7);assertThrows(IllegalStateException.class,()->start(ref[0]));assertNotNull(start(ref[0]));
 }

 @Test void epochChangeDuringConsentCannotPublishOldAdmission(){
  ServerAvatarConstraints[] ref=new ServerAvatarConstraints[1];int[] sends={0};
  ref[0]=new ServerAvatarConstraints(v->true,(v,data)->sends[0]++,()->0,e->{throw e;},(v,t,id,o,h,r)->true);
  PeerProgramFixture.negotiate(ref[0],viewer,7);var p=new AvatarConstraints.Point(0,0,0);sends[0]=0;
  assertThrows(IllegalStateException.class,()->PeerProgramFixture.start(ref[0],viewer,owner,UUID.randomUUID(),a,b,p,0,new AvatarConstraints.State(0,0,0,0,p),1000,()->{ref[0].negotiate(viewer,8,AvatarConstraints.VERSION);return true;}));
  assertEquals(0,sends[0]);PeerProgramFixture.negotiate(ref[0],viewer,8);assertNotNull(start(ref[0]));
 }
}

package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeerProgramAdmissionTest {
 final UUID viewer=UUID.randomUUID();final ActionId owner=new ActionId("test:program");
 final AvatarContacts.BindingRef a=ref(),b=ref();final List<Wire.Packet> sent=new ArrayList<>();long now;
 final ServerAvatarConstraints service=new ServerAvatarConstraints(v->true,(v,p)->sent.add(Wire.decode(p)),()->now,e->{throw e;},(v,t,id,o,h,r)->true);
 static AvatarContacts.BindingRef ref(){return new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);}
 AvatarWire.Features feature(long epoch,int version){return new AvatarWire.Features(epoch,new Avatars.Support(version,Set.of()));}
 PeerPoseProgram.Pair program(){var p=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(1))));return new PeerPoseProgram.Pair(p,p);}
 AvatarConstraints.Point point(){return new AvatarConstraints.Point(0,0,0);}
 AvatarConstraints.State state(){return new AvatarConstraints.State(0,0,0,0,point());}
 UUID start(){return service.startProgrammed(viewer,owner,UUID.randomUUID(),a,b,point(),0,state(),1000,()->true,program());}
 AvatarConstraintWire.Message peer(int index){return AvatarConstraintWire.decode(((Wire.AvatarConstraintData)sent.get(index)).payload());}
 @Test void negotiationIsRequiredAndProgramsStopBeingResentAfterGenuineAck(){
  service.negotiate(viewer,7,AvatarConstraints.VERSION);assertThrows(UnsupportedOperationException.class,this::start);service.consumePoseProgramFeatures(viewer,7,feature(7,AvatarWire.PEER_PROGRAM_ACK_VERSION));assertFalse(service.poseProgramSupported(viewer));
  assertTrue(service.consumePoseProgramFeatures(viewer,7,feature(7,16)));assertTrue(service.consumePoseProgramFeatures(viewer,7,feature(7,17)));assertFalse(service.poseProgramSupported(viewer));
  service.offerPoseProgram(viewer,7);for(int old:List.of(16,17,18,19)){assertTrue(service.consumePoseProgramFeatures(viewer,7,feature(7,old)));assertFalse(service.poseProgramSupported(viewer));}service.consumePoseProgramFeatures(viewer,7,feature(6,AvatarWire.PEER_PROGRAM_ACK_VERSION));assertFalse(service.poseProgramSupported(viewer));service.consumePoseProgramFeatures(viewer,7,feature(7,AvatarWire.PEER_PROGRAM_ACK_VERSION));assertTrue(service.poseProgramSupported(viewer));
  UUID token=start();int start=sent.size()-1;assertInstanceOf(AvatarConstraintWire.ProgramSet.class,peer(start));assertTrue(service.update(viewer,token,state(),1000));assertInstanceOf(AvatarConstraintWire.ProgramSet.class,peer(sent.size()-1));
  service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,1));assertFalse(service.ready(viewer,token));service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,2));assertTrue(service.ready(viewer,token));assertTrue(service.update(viewer,token,state(),1000));assertInstanceOf(AvatarConstraintWire.Set.class,peer(sent.size()-1));
  service.stop(viewer,token);assertFalse(service.update(viewer,token,state(),1000));service.negotiate(viewer,8,AvatarConstraints.VERSION);assertFalse(service.poseProgramSupported(viewer));
 }
 @Test void incompatiblePeerVersionCannotStartAProgram(){service.negotiate(viewer,7,1);assertFalse(service.supported(viewer));assertThrows(UnsupportedOperationException.class,this::start);}
 @Test void delayedReceiptStopsProgramFloodWithoutClaimingCurrentReadinessAndRecoversAfterSilence(){
  service.negotiate(viewer,7,AvatarConstraints.VERSION);service.offerPoseProgram(viewer,7);service.consumePoseProgramFeatures(viewer,7,feature(7,AvatarWire.PEER_PROGRAM_ACK_VERSION));
  UUID token=start();service.update(viewer,token,state(),1000);service.update(viewer,token,state(),1000);
  service.acknowledge(viewer,new AvatarConstraintWire.Ready(6,token,1));
  service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,99));
  service.update(viewer,token,state(),1000);assertInstanceOf(AvatarConstraintWire.ProgramSet.class,peer(sent.size()-1));
  service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,1));assertFalse(service.ready(viewer,token));
  service.update(viewer,token,state(),1000);assertInstanceOf(AvatarConstraintWire.Set.class,peer(sent.size()-1));
  now=334;service.update(viewer,token,state(),1000);assertInstanceOf(AvatarConstraintWire.ProgramSet.class,peer(sent.size()-1));
  service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,6));assertTrue(service.ready(viewer,token));
  service.stop(viewer,token);service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,6));assertFalse(service.ready(viewer,token));
 }
 @Test void updateBeforeReceiptResendsProgram(){
  service.negotiate(viewer,7,AvatarConstraints.VERSION);service.offerPoseProgram(viewer,7);service.consumePoseProgramFeatures(viewer,7,feature(7,AvatarWire.PEER_PROGRAM_ACK_VERSION));
  UUID token=start();assertTrue(service.update(viewer,token,state(),1000));assertInstanceOf(AvatarConstraintWire.ProgramSet.class,peer(sent.size()-1));
 }
}

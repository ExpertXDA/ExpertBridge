package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RelativeProgramPresentationTest {
    @Test void programmableRelativeNeedsNewCapabilityAndRecoversLostProgram() {
        UUID viewer=UUID.randomUUID();ActionId owner=new ActionId("test:generic");long[] now={100};boolean[] consent={true},source={true};
        var sent=new ArrayList<byte[]>();
        var service=new ServerAvatarConstraints(v->true,(v,bytes)->sent.add(bytes),()->now[0],e->{throw e;},
                (v,t,a,o,h,r)->true,(v,o,a,b,s)->source[0]);
        var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);
        var b=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"b".repeat(64),1);
        var p=new AvatarConstraints.Point(0,0,0);
        var state=new AvatarConstraints.State(20,0,0,.5f,p);
        var policy=new RelativePresentationPolicy(100,500,.75);
        var roots=new PairedPresentationSnapshot.PointPair(new AvatarConstraints.Point(1,0,0),0,p,0);
        var sources=new RelativePresentationSources(UUID.randomUUID(),new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()),new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()));
        var output=new PeerPoseProgram.Output("bone.left_leg.rx",WorldVisuals.Expr.constant(0));
        var pair=new PeerPoseProgram.Pair(new PeerPoseProgram(List.of(),List.of(output)),new PeerPoseProgram(List.of(),List.of()));
        service.negotiate(viewer,7,AvatarConstraints.VERSION);
        service.offerPoseProgram(viewer,7);
        service.consumePoseProgramFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.PEER_PROGRAM_ACK_VERSION,Set.of())));
        service.offerRelative(viewer,7);service.relativeFeatures(viewer,7);
        UUID token=service.startProgrammed(viewer,owner,UUID.randomUUID(),a,b,p,0,state,1000,()->consent[0],pair);
        service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,1));
        assertFalse(service.relativeProgramPresentationSupported(viewer));
        assertFalse(service.updateRelative(viewer,token,owner,state,1000,policy,new PairedPresentationSnapshot(roots,100),sources));
        service.consumeRelativeProgramFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.RELATIVE_PROGRAM_ACK_VERSION,Set.of())));
        assertFalse(service.relativeProgramPresentationSupported(viewer),"unsolicited ACK cannot enable the feature");
        service.offerRelativeProgram(viewer,7);
        service.consumeRelativeProgramFeatures(viewer,7,new AvatarWire.Features(8,new Avatars.Support(AvatarWire.RELATIVE_PROGRAM_ACK_VERSION,Set.of())));
        assertFalse(service.relativeProgramPresentationSupported(viewer),"ACK must match the negotiated epoch");
        service.consumeRelativeProgramFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.RELATIVE_PROGRAM_ACK_VERSION,Set.of(Avatars.Capability.STATIC_QUADS))));
        assertFalse(service.relativeProgramPresentationSupported(viewer),"capability mask must be empty");
        service.consumeRelativeProgramFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.RELATIVE_PROGRAM_ACK_VERSION,Set.of())));
        assertTrue(service.relativeProgramPresentationSupported(viewer));
        assertTrue(service.updateRelative(viewer,token,owner,state,1000,policy,new PairedPresentationSnapshot(roots,100),sources));
        var relative=assertInstanceOf(AvatarConstraintWire.RelativeSet.class,last(sent));
        assertEquals(AvatarConstraints.Kind.PROGRAMMABLE,relative.grant().kind());
        assertEquals(relative,AvatarConstraintWire.decode(AvatarConstraintWire.encode(relative)));
        now[0]=500;
        assertTrue(service.updateRelative(viewer,token,owner,state,1000,policy,new PairedPresentationSnapshot(roots,500),sources));
        var resent=assertInstanceOf(AvatarConstraintWire.ProgramSet.class,last(sent));
        assertEquals(pair,resent.program());
        service.acknowledge(viewer,new AvatarConstraintWire.Ready(7,token,resent.grant().revision()));
        now[0]=501;
        assertTrue(service.updateRelative(viewer,token,owner,state,1000,policy,new PairedPresentationSnapshot(roots,501),sources));
        assertInstanceOf(AvatarConstraintWire.RelativeSet.class,last(sent));
        source[0]=false;service.tick();assertInstanceOf(AvatarConstraintWire.RelativeClear.class,last(sent));
        source[0]=true;assertTrue(service.updateRelative(viewer,token,owner,state,1000,policy,new PairedPresentationSnapshot(roots,502),sources));
        assertInstanceOf(AvatarConstraintWire.RelativeSet.class,last(sent));
        consent[0]=false;service.tick();assertInstanceOf(AvatarConstraintWire.Stop.class,last(sent));consent[0]=true;
        service.offerRootedPose(viewer,7);
        service.consumeRootedFeatures(viewer,7,new AvatarWire.Features(7,new Avatars.Support(AvatarWire.ROOTED_PEER_ACK_VERSION,Set.of())));
        var z=WorldVisuals.Expr.constant(0);
        var rooted=new PeerPoseProgram.Rooted(new PeerPoseProgram.Advanced(pair.first(),pair.second(),null,List.of(),List.of()),new PeerRootProgram(List.of(),List.of(),z,z,z,z));
        UUID rootedToken=service.startRooted(viewer,owner,UUID.randomUUID(),a,b,p,0,state,1000,()->true,rooted);
        assertFalse(service.updateRelative(viewer,rootedToken,owner,state,1000,policy,new PairedPresentationSnapshot(roots,501),sources),"rooted and relative projections cannot compete");
        service.negotiate(viewer,8,AvatarConstraints.VERSION);
        assertFalse(service.relativeProgramPresentationSupported(viewer));
    }
    private static AvatarConstraintWire.Message last(List<byte[]> sent){return AvatarConstraintWire.decode(((Wire.AvatarConstraintData)Wire.decode(sent.getLast())).payload());}
}

package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expertbridge.core.ServerOwnerCleanupFailureTest.*;

/** Real BridgeServer routing/lifecycle plus real camera/avatar/touch services and faulting transport. */
class BridgeCleanupFailureTest {
    record Packet(UUID viewer, Wire.Packet packet) {}
    static final class Fixture {
        long now; boolean failStops, failReporter;
        final List<Packet> sent = new ArrayList<>();
        final List<ExpertBridgeApi.SessionEvent> changes = new ArrayList<>();
        final BridgeServer server = new BridgeServer("test", "first", "1.0.0", 128, 100, 5000,
                new BridgeServer.Transport() {
                    public void send(UUID viewer, byte[] bytes) {
                        Wire.Packet packet=Wire.decode(bytes);sent.add(new Packet(viewer,packet));
                        Object nested=packet instanceof Wire.CameraData m?CameraWire.decode(m.payload())
                                :packet instanceof Wire.AvatarData m?AvatarWire.decode(m.payload())
                                :packet instanceof Wire.FreeTouchData m?FreeTouchWire.decode(m.payload()):null;
                        if(failStops&&isStop(nested))throw new IllegalStateException("transport");
                    }
                    public void warn(UUID viewer,ClientState state) {}
                },()->now,error->{if(failReporter)throw new IllegalArgumentException("reporter");});
        final ServerCameras cameras=(ServerCameras)server.cameras();
        final ServerAvatars avatars=(ServerAvatars)server.avatars();
        final ServerAvatarFreeTouches touch=(ServerAvatarFreeTouches)server.avatarFreeTouches();
        final String hash=avatars.registerProfile(OWNER,new Avatars.Profile("bridge-cleanup",Avatars.Mode.REPLACE,Set.of(),List.of(),new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1)));
        Fixture(){server.onSession(changes::add);}
        void receive(UUID viewer,Wire.Packet packet){server.receive(viewer,Wire.encode(packet));}
        long epoch(UUID viewer){return sent.stream().filter(p->p.viewer.equals(viewer)&&p.packet instanceof Wire.Welcome).mapToLong(p->((Wire.Welcome)p.packet).epoch()).reduce((a,b)->b).orElseThrow();}
        long revision(UUID viewer){return sent.stream().filter(p->p.viewer.equals(viewer)&&p.packet instanceof Wire.Manifest).mapToLong(p->((Wire.Manifest)p.packet).revision()).reduce((a,b)->b).orElseThrow();}
        void connect(UUID viewer){server.connect(viewer);receive(viewer,new Wire.Hello(1,"1.0.0-dev.1"));consent(viewer);}
        void consent(UUID viewer){receive(viewer,new Wire.Consent(epoch(viewer),true));receive(viewer,new Wire.Ack(epoch(viewer),revision(viewer)));assertEquals(ClientState.ACTIVE,server.state(viewer));negotiate(viewer);}
        void negotiate(UUID viewer){long e=epoch(viewer);receive(viewer,new Wire.CameraData(CameraWire.encode(new CameraWire.Features(e,5))));receive(viewer,new Wire.AvatarData(AvatarWire.encode(new AvatarWire.Features(e,SUPPORT))));receive(viewer,new Wire.FreeTouchData(FreeTouchWire.encode(new FreeTouchWire.Features(e,AvatarFreeTouches.VERSION))));}
        UUID start(UUID viewer){
            long epoch=epoch(viewer);UUID target=UUID.randomUUID();
            var placement=new Avatars.Placement("minecraft:overworld",0,0,0,0,1);
            var actor=avatars.bind(viewer,viewer,OWNER,hash,10_000,placement);
            var recipient=avatars.bind(viewer,target,OWNER,hash,10_000,placement);
            for(var binding:List.of(actor,recipient))receive(viewer,new Wire.AvatarData(AvatarWire.encode(new AvatarWire.Ready(epoch,binding))));
            UUID token=touch.start(viewer,OWNER,UUID.randomUUID(),new AvatarContacts.BindingRef(actor.token(),viewer,hash,1),new AvatarContacts.BindingRef(recipient.token(),target,hash,1),true,AvatarFreeTouches.Settings.DEFAULT,AvatarFreeTouches.State.IDLE,10_000,()->true);
            cameras.start(viewer,OWNER,POSE,true,10_000);return token;
        }
        void empty(){assertTrue(map(cameras,"sessions").isEmpty());assertTrue(map(touch,"grants").isEmpty());assertTrue(map(avatars,"bindings").isEmpty());}
        int pending(Object service){return ((ExactRetirements)field(service,"retiring")).size();}
        void noPending(){for(Object service:List.of(cameras,touch,avatars))assertEquals(0,pending(service));}
    }
    @Test void disconnectAttemptsAllServicesAndListenersAfterCameraTransportFailure(){
        Fixture f=new Fixture();UUID viewer=UUID.randomUUID();f.connect(viewer);f.start(viewer);
        f.server.onSession(e->{if(!e.connected())throw new IllegalStateException("listener");});
        List<ExpertBridgeApi.SessionEvent> last=new ArrayList<>();f.server.onSession(last::add);
        f.failStops=f.failReporter=true;
        RuntimeException error=assertThrows(RuntimeException.class,()->f.server.disconnect(viewer));
        assertEquals("transport",error.getMessage());f.empty();f.noPending();assertTrue(map(f.server,"sessions").isEmpty());
        assertEquals(ClientState.UNKNOWN,f.server.state(viewer));assertFalse(f.touch.supported(viewer));assertFalse(f.cameras.supported(viewer));assertEquals(Avatars.Support.none(),f.avatars.support(viewer));
        assertEquals(1,last.size());assertFalse(last.getFirst().connected());
    }
    @Test void disconnectAllAndShutdownStyleCleanupCannotStrandLaterViewer(){
        Fixture f=new Fixture();for(int i=0;i<3;i++){UUID viewer=UUID.randomUUID();f.connect(viewer);f.start(viewer);}
        f.failStops=true;assertThrows(RuntimeException.class,f.server::disconnectAll);
        f.empty();f.noPending();assertTrue(map(f.server,"sessions").isEmpty());
        assertEquals(3,f.changes.stream().filter(e->!e.connected()).count());
        f.failStops=false;f.now=250;int sent=f.sent.size();f.server.tick();assertEquals(sent,f.sent.size());
    }
    @Test void sameEpochConsentRevocationKeepsUncertainIdentitiesUntilRecovery(){
        Fixture f=new Fixture();UUID viewer=UUID.randomUUID();f.connect(viewer);UUID old=f.start(viewer);long epoch=f.epoch(viewer);
        f.failStops=true;assertThrows(RuntimeException.class,()->f.receive(viewer,new Wire.Consent(epoch,false)));
        f.empty();assertEquals(ClientState.DENIED,f.server.state(viewer));assertEquals(1,f.pending(f.cameras));assertEquals(1,f.pending(f.touch));assertEquals(2,f.pending(f.avatars));
        f.consent(viewer);assertEquals(epoch,f.epoch(viewer));assertFalse(f.avatars.prepare(viewer,OWNER,f.hash));assertThrows(IllegalStateException.class,()->f.start(viewer));
        assertFalse(f.touch.update(viewer,old,AvatarFreeTouches.State.IDLE,1000));
        f.failStops=false;f.now=250;f.server.tick();f.noPending();assertNotEquals(old,f.start(viewer));
    }
    @Test void backendSwitchFinalizesNewEpochDespiteTransportAndReporterFailures(){
        Fixture f=new Fixture();UUID viewer=UUID.randomUUID();f.connect(viewer);f.start(viewer);long old=f.epoch(viewer);
        f.server.onSession(e->{if(e.backend().equals("second"))throw new IllegalStateException("listener");});f.failStops=f.failReporter=true;
        assertThrows(RuntimeException.class,()->f.server.switchBackend(viewer,"second"));
        f.empty();f.noPending();assertEquals(ClientState.UNKNOWN,f.server.state(viewer));
        var event=f.changes.getLast();assertEquals("second",event.backend());assertNotEquals(old,event.epoch());assertTrue(event.connected());
    }
    @Test void expiryTickRunsRemainingServicesEvenWhenCameraReporterThrows(){
        Fixture f=new Fixture();UUID viewer=UUID.randomUUID();f.connect(viewer);f.start(viewer);f.now=10_000;f.failStops=f.failReporter=true;
        assertThrows(RuntimeException.class,f.server::tick);f.empty();assertEquals(1,f.pending(f.cameras));assertEquals(1,f.pending(f.touch));assertEquals(2,f.pending(f.avatars));
        f.failStops=f.failReporter=false;f.now+=250;f.server.tick();f.noPending();
    }
    @Test void allHoldEndsAndSessionFinalizerSurviveThrowingCallbackAndReporter(){
        Fixture f=new Fixture();UUID viewer=UUID.randomUUID();
        var first=new ActionId("test:first");var second=new ActionId("test:second");
        for(ActionId id:List.of(first,second))f.server.register(new ActionDefinition(id,"test","title","description",Set.of(EventType.values()),List.of(71),Scope.BACKEND));
        f.connect(viewer);for(ActionId id:List.of(first,second))f.server.availability(viewer,id,true);
        f.receive(viewer,new Wire.Ack(f.epoch(viewer),f.revision(viewer)));
        f.receive(viewer,new Wire.Input(f.epoch(viewer),1,first,EventType.HOLD_START));f.receive(viewer,new Wire.Input(f.epoch(viewer),2,second,EventType.HOLD_START));
        Object session=map(f.server,"sessions").get(viewer);assertEquals(2,map(session,"holds").size());
        List<InputEvent> ends=new ArrayList<>();f.server.onInput(e->{if(e.type()==EventType.HOLD_END)throw new IllegalStateException("hold listener");});f.server.onInput(ends::add);f.failReporter=true;
        assertThrows(RuntimeException.class,()->f.server.disconnect(viewer));assertTrue(map(session,"holds").isEmpty());assertEquals(2,ends.size());assertTrue(map(f.server,"sessions").isEmpty());
    }
    @Test void reconnectCreatesNewInactiveEpochAfterFailedPriorCleanup(){
        Fixture f=new Fixture();UUID viewer=UUID.randomUUID();f.connect(viewer);f.start(viewer);long old=f.epoch(viewer);f.failStops=true;
        assertThrows(RuntimeException.class,()->f.server.connect(viewer));f.empty();f.noPending();assertEquals(ClientState.UNKNOWN,f.server.state(viewer));
        var event=f.changes.getLast();assertNotEquals(old,event.epoch());assertTrue(event.connected());
        f.failStops=false;f.receive(viewer,new Wire.Hello(1,"1.0.0-dev.1"));f.consent(viewer);f.start(viewer);
    }
}

package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class CameraTest {
    @Test void epochAndVersionRevokeOldControl(){
        service.negotiate(player,5,Cameras.VERSION);var first=service.start(player,new ActionId("test:camera"),pose,true,1000);service.onPointer(input::add);
        service.negotiate(player,6,Cameras.VERSION);assertFalse(service.update(player,first,pose,true,1000));service.receive(player,new CameraWire.Pointer(5,first,1,1,1));assertTrue(input.isEmpty());
        var second=service.start(player,new ActionId("test:camera"),pose,true,1000);service.negotiate(player,6,1);assertFalse(service.supported(player));assertFalse(service.update(player,second,pose,true,1000));
        service.negotiate(player,6,Cameras.VERSION);service.start(player,new ActionId("test:camera"),pose,true,1000);active=false;service.negotiate(player,6,Cameras.VERSION);active=true;assertFalse(service.supported(player));
    }
    @Test void replayAdmissionIsEpochBoundedAndFailClosed(){
        var ledger=new CameraAdmission();UUID a=UUID.randomUUID(),b=UUID.randomUUID();assertTrue(ledger.accept(a,1));ledger.stop(a);assertFalse(ledger.accept(a,2));assertTrue(ledger.accept(b,3));assertFalse(ledger.accept(UUID.randomUUID(),2));
        UUID unseen=UUID.randomUUID();ledger.stop(unseen);assertFalse(ledger.accept(unseen,4));for(int i=0;i<1025;i++)ledger.stop(UUID.randomUUID());assertFalse(ledger.accept(UUID.randomUUID(),9));ledger.reset();assertTrue(ledger.accept(a,1));
    }
    long now; boolean active=true;UUID player=UUID.randomUUID();
    List<CameraWire.Message> sent=new ArrayList<>();List<Cameras.Pointer> input=new ArrayList<>();
    Cameras.Pose pose=new Cameras.Pose(null,null,1,2,3,20,30,40);
    ServerCameras service=new ServerCameras(p->active,(p,b)->sent.add(CameraWire.decode(((Wire.CameraData)Wire.decode(b)).payload())),()->now,e->{throw e;});
    @Test void codecRoundTripAndLimits(){
        for(var m:List.of(new CameraWire.Features(4,1),new CameraWire.Set(4,player,2,pose,true,1000),new CameraWire.Stop(4,player),new CameraWire.Pointer(4,player,1,3.5,-7))){assertEquals(m,CameraWire.decode(CameraWire.encode(m)));}
        assertThrows(IllegalArgumentException.class,()->new Cameras.Pose(null,null,Double.NaN,0,0,0,0,0));
        assertThrows(IllegalArgumentException.class,()->new CameraWire.Pointer(1,player,1,Double.POSITIVE_INFINITY,0));
        assertThrows(IllegalArgumentException.class,()->new CameraWire.Set(1,player,1,pose,true,30001));
        assertThrows(IllegalArgumentException.class,()->CameraWire.decode(new byte[769]));
        byte[] b=CameraWire.encode(new CameraWire.Features(4,1));assertThrows(IllegalArgumentException.class,()->CameraWire.decode(Arrays.copyOf(b,b.length+1)));
    }
    @Test void consentNegotiationEpochReplaySessionAndLease(){
        assertFalse(service.supported(player));assertThrows(IllegalStateException.class,()->service.start(player,new ActionId("test:camera"),pose,true,1000));
        active=false;service.negotiate(player,5,Cameras.VERSION);active=true;assertFalse(service.supported(player));
        service.negotiate(player,5,Cameras.VERSION);var id=service.start(player,new ActionId("test:camera"),pose,true,1000);service.onPointer(input::add);
        service.receive(player,new CameraWire.Pointer(4,id,1,1,2));service.receive(player,new CameraWire.Pointer(5,UUID.randomUUID(),1,1,2));assertTrue(input.isEmpty());
        service.receive(player,new CameraWire.Pointer(5,id,1,1,2));service.receive(player,new CameraWire.Pointer(5,id,1,1,2));assertEquals(1,input.size());
        now=1000;service.receive(player,new CameraWire.Pointer(5,id,2,1,2));assertEquals(1,input.size());service.tick();assertInstanceOf(CameraWire.Stop.class,sent.getLast());
        service.disconnect(player);assertFalse(service.supported(player));
    }
    @Test void boundedRateStopAndRevocation(){
        service.negotiate(player,5,Cameras.VERSION);var id=service.start(player,new ActionId("test:camera"),pose,true,30000);var sub=service.onPointer(input::add);
        for(int i=1;i<=80;i++)service.receive(player,new CameraWire.Pointer(5,id,i,1,2));assertEquals(40,input.size());
        now=1000;service.receive(player,new CameraWire.Pointer(5,id,81,1,2));assertEquals(41,input.size());
        service.update(player,id,pose,false,1000);service.receive(player,new CameraWire.Pointer(5,id,82,1,2));assertEquals(41,input.size());
        active=false;service.tick();assertInstanceOf(CameraWire.Stop.class,sent.getLast());sub.close();
    }
    @Test void stopOwnerClearsOnlyOwnedSessions(){
        var other=UUID.randomUUID();var a=new ActionId("one:camera");var b=new ActionId("two:camera");
        service.negotiate(player,5,Cameras.VERSION);service.negotiate(other,6,Cameras.VERSION);
        var first=service.start(player,a,pose,true,1000);var second=service.start(other,b,pose,true,1000);
        service.stopOwner(a);assertFalse(service.update(player,first,pose,true,1000));assertTrue(service.update(other,second,pose,true,1000));
    }
    @Test void namespaceOwnershipAndThreadConfinement(){
        service.negotiate(player,5,Cameras.VERSION);service.start(player,new ActionId("one:camera"),pose,true,1000);
        assertThrows(IllegalStateException.class,()->service.start(player,new ActionId("two:camera"),pose,true,1000));
        var failure=new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var t=new Thread(()->{try{service.supported(player);}catch(Throwable e){failure.set(e);}});t.start();
        try{t.join();}catch(InterruptedException e){throw new AssertionError(e);}assertInstanceOf(IllegalStateException.class,failure.get());
    }
    @Test void replacementStopsPreviousToken(){
        service.negotiate(player,5,Cameras.VERSION);var first=service.start(player,new ActionId("test:camera"),pose,true,1000);var second=service.start(player,new ActionId("test:camera"),pose,false,1000);
        assertNotEquals(first,second);assertInstanceOf(CameraWire.Stop.class,sent.get(1));assertFalse(service.update(player,first,pose,true,1000));
        service.stop(player,first);assertEquals(3,sent.size());service.stop(player,second);assertEquals(4,sent.size());
    }
}

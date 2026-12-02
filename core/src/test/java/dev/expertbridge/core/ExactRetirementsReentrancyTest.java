package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Reentrant in-process transport callbacks, without network or platform runtime. */
class ExactRetirementsReentrancyTest {
    static final ActionId OWNER = new ActionId("test:reentrant-cleanup");
    static final Cameras.Pose POSE = new Cameras.Pose(null,null,0,0,0,0,0,0);

    @Test void productionCameraRetrySurvivesOtherViewerDisconnect() { cameraTransition(false); }
    @Test void productionCameraRetrySurvivesOtherViewerEpochChange() { cameraTransition(true); }
    private void cameraTransition(boolean newEpoch) {
        long[] now={0}; boolean[] fail={false}, reset={false};
        UUID a=new UUID(1,1),b=new UUID(2,2); ServerCameras[] service=new ServerCameras[1];
        List<CameraWire.Message> messages=new ArrayList<>();
        service[0]=new ServerCameras(v->true,(v,data)->{
            messages.add(CameraWire.decode(((Wire.CameraData)Wire.decode(data)).payload()));
            if(fail[0])throw new IllegalStateException("transport");
            if(reset[0]){
                reset[0]=false;UUID other=v.equals(a)?b:a;
                if(newEpoch)service[0].negotiate(other,2,5);else service[0].disconnect(other);
            }
        },()->now[0],error->{throw error;});
        for(UUID v:List.of(a,b)){service[0].negotiate(v,1,5);service[0].start(v,OWNER,POSE,false,1000);}
        fail[0]=true;assertThrows(IllegalStateException.class,()->service[0].stopOwner(OWNER));
        fail[0]=false;reset[0]=true;now[0]=250;
        assertDoesNotThrow(service[0]::tick);int count=messages.size();
        assertDoesNotThrow(service[0]::tick);assertEquals(count,messages.size(),"old identity must not be resurrected");
    }
    @Test void acceptedOldAttemptCannotRemoveReplacementWithIdenticalKey() { replacement(false); }
    @Test void failedOldAttemptCannotRequeueOrDelayReplacementWithIdenticalKey() { replacement(true); }
    private void replacement(boolean failOld) {
        UUID viewer=UUID.randomUUID(),token=UUID.randomUUID();ExactRetirements[] ledger=new ExactRetirements[1];
        List<Integer> sent=new ArrayList<>();
        ledger[0]=new ExactRetirements((v,packet)->{
            sent.add((int)packet[0]);
            if(packet[0]==1){
                ledger[0].disconnect(v);
                ledger[0].queuedRetire(v,1,token,OWNER,new byte[]{2});
                if(failOld)throw new IllegalStateException("old attempt failed after reset");
            }
        },()->0);
        ledger[0].queuedRetire(viewer,1,token,OWNER,new byte[]{1});
        var failures=new ExactRetirements.Failures();ledger[0].tick(0,failures);
        if(failOld)assertThrows(IllegalStateException.class,failures::throwIfAny);else failures.throwIfAny();
        assertEquals(1,ledger[0].size());assertTrue(ledger[0].contains(viewer));assertEquals(List.of(1),sent);
        var next=new ExactRetirements.Failures();ledger[0].tick(0,next);next.throwIfAny();
        assertEquals(List.of(1,2),sent);assertEquals(0,ledger[0].size());assertFalse(ledger[0].contains(viewer));
        ledger[0].tick(30_000,new ExactRetirements.Failures());assertEquals(List.of(1,2),sent);
    }
    @Test void nestedTickAndRetireCallsCannotExceedOuterSixtyFourSendBudget() {
        ExactRetirements[] ledger=new ExactRetirements[1];int[] sends={0};boolean[] first={true};
        ledger[0]=new ExactRetirements((viewer,packet)->{
            sends[0]++;
            if(first[0]){
                first[0]=false;
                ledger[0].tick(0,new ExactRetirements.Failures());
                ledger[0].retire(UUID.randomUUID(),1,UUID.randomUUID(),OWNER,new byte[]{1});
            }
        },()->0);
        for(int i=0;i<80;i++)ledger[0].queuedRetire(UUID.randomUUID(),1,UUID.randomUUID(),OWNER,new byte[]{0});
        ledger[0].tick(0,new ExactRetirements.Failures());
        assertEquals(64,sends[0]);assertEquals(17,ledger[0].size());
        ledger[0].tick(0,new ExactRetirements.Failures());assertEquals(81,sends[0]);assertEquals(0,ledger[0].size());
    }
    @Test void immediateSendReenteringTickDoesNotResendItsInFlightIdentity() {
        ExactRetirements[] ledger=new ExactRetirements[1];int[] sends={0};
        ledger[0]=new ExactRetirements((viewer,packet)->{sends[0]++;if(sends[0]==1)ledger[0].tick(0,new ExactRetirements.Failures());},()->0);
        ledger[0].retire(UUID.randomUUID(),1,UUID.randomUUID(),OWNER,new byte[]{0});
        assertEquals(1,sends[0]);assertEquals(0,ledger[0].size());
        ledger[0].tick(0,new ExactRetirements.Failures());assertEquals(1,sends[0]);
    }
    @Test void nestedExpiryCollectionCannotDropOuterSendDeferral() {
        int[] sends={0};var ledger=new ExactRetirements((viewer,packet)->sends[0]++,()->0);
        ledger.deferSends(true);ledger.deferSends(true);ledger.deferSends(false);
        ledger.retire(UUID.randomUUID(),1,UUID.randomUUID(),OWNER,new byte[]{0});
        assertEquals(0,sends[0]);ledger.deferSends(false);ledger.tick(0,new ExactRetirements.Failures());assertEquals(1,sends[0]);
    }
}

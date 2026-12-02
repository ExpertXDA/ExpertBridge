package dev.expertbridge.core;

import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.function.*;
import static org.junit.jupiter.api.Assertions.*;

class ReleasedVisualAdversarialTest {
    record Sent(UUID token, long revision, MutableHumanoidAppearance appearance) {}
    static class Hooks implements FreeTouchReleasedLedger.Hooks {
        long now; int releases, renewals, stops, storage;
        int lastLease; final List<Sent> sent=new ArrayList<>();
        Runnable onAccept=()->{},onSend=()->{},onValid=()->{},onRenew=()->{},onStop=()->{},onStorage=()->{};
        final Set<UUID> invalid=new HashSet<>();
        FreeTouchReleasedLedger ledger;
        Hooks(){ledger=new FreeTouchReleasedLedger(()->now,this,e->{});}
        public boolean valid(FreeTouchReleasedLedger.Identity id){onValid.run();return !invalid.contains(id.token());}
        public boolean acceptsAppearance(FreeTouchReleasedLedger.Identity id,MutableHumanoidAppearance a){onAccept.run();return true;}
        public boolean renewStorage(FreeTouchReleasedLedger.Identity id,int lease){renewals++;lastLease=lease;onRenew.run();return true;}
        public void releaseStorage(FreeTouchReleasedLedger.Identity id){storage++;onStorage.run();}
        public void sendRelease(FreeTouchReleasedLedger.Identity id){releases++;}
        public void sendAppearance(FreeTouchReleasedLedger.Identity id,long r,MutableHumanoidAppearance a){sent.add(new Sent(id.token(),r,a));onSend.run();}
        public void retireStop(FreeTouchReleasedLedger.Identity id){stops++;onStop.run();}
        FreeTouchReleasedLedger.Status state(FreeTouchReleasedLedger.Identity id){return ledger.status(id).orElseThrow();}
        void start(FreeTouchReleasedLedger.Identity id){assertTrue(ledger.begin(id));assertTrue(ledger.ackReleased(id.viewer(),id.epoch(),id.token()));}
    }
    static FreeTouchReleasedLedger.Identity id(){return id(UUID.randomUUID());}
    static FreeTouchReleasedLedger.Identity id(UUID viewer){return new FreeTouchReleasedLedger.Identity(viewer,7,UUID.randomUUID(),new ActionId("review:owner"),UUID.randomUUID(),new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1));}
    static MutableHumanoidAppearance a(int arms){return new MutableHumanoidAppearance(true,arms,true,2f,-0f,8f,4,.8f);}

    @Test void reentrantAcceptCannotRollBackAlreadyAcceptedHigherRevision(){
        var h=new Hooks();var id=id();h.start(id);
        h.onAccept=()->{h.onAccept=()->{};assertTrue(h.ledger.desired(id,2,a(2)));};
        h.ledger.desired(id,1,a(1));
        assertEquals(2,h.state(id).desiredRevision(),"Nested accepted revision 2 must survive outer revision 1");
        h.ledger.tick();assertEquals(2,h.sent.getLast().revision());assertEquals(a(2),h.sent.getLast().appearance());
    }
    @Test void reusedFailureAndThrowingSinkCannotAccumulateUnboundedSuppressedExceptions(){
        var h=new Hooks();var same=new IllegalStateException("reused transport failure");
        h.onValid=()->{throw same;};
        h.ledger=new FreeTouchReleasedLedger(()->h.now,h,e->{throw new IllegalStateException("sink unavailable");});
        for(int i=0;i<1000;i++)assertFalse(h.ledger.begin(id()));
        assertEquals(0,h.ledger.size());
        assertTrue(h.ledger.lastFailure().orElseThrow().getSuppressed().length<=2,"constant-size lastFailure diagnostic grew to "+same.getSuppressed().length);
    }
    @Test void reusedCleanupFailuresCannotGrowDiagnosticEvenWhenErrorSinkSucceeds(){
        var h=new Hooks();var stop=new IllegalStateException("reused stop failure");var storage=new IllegalStateException("reused storage failure");
        h.onStop=()->{throw stop;};h.onStorage=()->{throw storage;};
        for(int i=0;i<1000;i++){var id=id();assertTrue(h.ledger.begin(id));h.ledger.stop(id.viewer(),id.token());}
        assertEquals(0,h.ledger.size());assertEquals(1000,h.stops);assertEquals(1000,h.storage);
        assertTrue(h.ledger.lastFailure().orElseThrow().getSuppressed().length<=2,"successful sink still retains "+stop.getSuppressed().length+" cleanup failures");
    }
    @Test void reentrantSaveCannotResendDifferentPayloadUnderAlreadySentRevision(){
        var h=new Hooks();var id=id();h.start(id);
        h.onAccept=()->{h.onAccept=()->{};assertTrue(h.ledger.desired(id,2,a(2)));h.ledger.tick();};
        h.ledger.desired(id,1,a(1));h.now=1000;h.ledger.tick();
        assertEquals(2,h.sent.size());assertEquals(2,h.sent.getFirst().revision());assertEquals(2,h.sent.getLast().revision());
        assertEquals(h.sent.getFirst().appearance(),h.sent.getLast().appearance(),"Same revision retransmission must not change its full snapshot");
    }
    @Test void reentrantTerminalFromAppearanceSendCannotReviveEntryOrDoubleRetire(){
        var h=new Hooks();var id=id();h.start(id);h.ledger.desired(id,1,a(1));
        h.onSend=()->{h.ledger.retired(id.viewer(),id.epoch(),id.token());h.ledger.stop(id.viewer(),id.token());};
        h.ledger.tick();assertEquals(0,h.ledger.size());assertEquals(1,h.storage);assertEquals(0,h.stops);
        assertFalse(h.ledger.ackApplied(id.viewer(),id.epoch(),id.token(),1));
    }
    @Test void reentrantNewSaveDuringSendKeepsOldSentAndNewDesiredUntilNextTick(){
        var h=new Hooks();var id=id();h.start(id);h.ledger.desired(id,1,a(0));
        h.onSend=()->{h.onSend=()->{};assertTrue(h.ledger.desired(id,2,a(2)));};
        h.ledger.tick();assertEquals(1,h.state(id).sentRevision());assertEquals(2,h.state(id).desiredRevision());
        h.ledger.tick();assertEquals(List.of(1L,2L),h.sent.stream().map(Sent::revision).toList());
    }
    @Test void rapidABAAndOldAppliedNeverRollBackLatestAfterSend(){
        var h=new Hooks();var id=id();h.start(id);h.ledger.desired(id,1,a(0));h.ledger.tick();
        h.ledger.desired(id,2,a(2));h.ledger.desired(id,3,a(0));h.ledger.tick();
        assertFalse(h.ledger.ackApplied(id.viewer(),7,id.token(),1));
        assertFalse(h.ledger.ackApplied(id.viewer(),7,id.token(),2));
        assertTrue(h.ledger.ackApplied(id.viewer(),7,id.token(),3));
        assertEquals(List.of(1L,3L),h.sent.stream().map(Sent::revision).toList());
        h.now=1000;h.ledger.tick();assertEquals(2,h.sent.size());assertEquals(3,h.state(id).appliedRevision());
    }
    @Test void all4096EntriesGetFair64WorkAndMassExpireDespiteWorkCap(){
        var h=new Hooks();var ids=new ArrayList<FreeTouchReleasedLedger.Identity>();
        for(int v=0;v<64;v++){UUID viewer=UUID.randomUUID();for(int i=0;i<64;i++){var id=id(viewer);ids.add(id);h.start(id);h.ledger.desired(id,1,a(i%3));}}
        assertEquals(4096,h.ledger.size());
        for(int tick=1;tick<=64;tick++){h.ledger.tick();assertEquals(tick*64,h.sent.size());}
        assertEquals(4096,h.sent.stream().map(Sent::token).distinct().count());
        h.now=30_000;h.ledger.tick();assertEquals(0,h.ledger.size());assertEquals(4096,h.storage);assertEquals(4096,h.stops);
    }
    @Test void retiredBeforeReceiptNoLongerRespondsToAnySameEpochOldEvent(){
        var h=new Hooks();var id=id();assertTrue(h.ledger.begin(id));assertTrue(h.ledger.retired(id.viewer(),7,id.token()));
        assertFalse(h.ledger.desired(id,Long.MAX_VALUE,a(1)));
        assertFalse(h.ledger.ackReleased(id.viewer(),7,id.token()));assertFalse(h.ledger.ackApplied(id.viewer(),7,id.token(),1));
        h.now=1_000_000;h.ledger.tick();assertEquals(0,h.ledger.size());assertEquals(1,h.releases);assertEquals(1,h.storage);
    }
    @Test void wrongFullIdentityDoesNotAffectOriginalEvenWithReusedToken(){
        var h=new Hooks();var id=id();h.start(id);
        var identities=List.of(new FreeTouchReleasedLedger.Identity(UUID.randomUUID(),7,id.token(),id.owner(),id.scene(),id.target()),new FreeTouchReleasedLedger.Identity(id.viewer(),8,id.token(),id.owner(),id.scene(),id.target()),new FreeTouchReleasedLedger.Identity(id.viewer(),7,id.token(),id.owner(),id.scene(),new AvatarContacts.BindingRef(id.target().token(),id.target().actor(),"b".repeat(64),1)));
        for(var wrong:identities){assertFalse(h.ledger.begin(wrong));assertFalse(h.ledger.desired(wrong,1,a(1)));assertTrue(h.ledger.status(wrong).isEmpty());}
        assertEquals(id,h.state(id).identity());assertEquals(0,h.storage);
    }
    @Test void last50msRenewAllowedAnd49msRenewFailsClosedAcrossNegativeClockOrigin(){
        for(int remaining:new int[]{50,49}){var h=new Hooks();h.now=-25_000;var id=id();h.start(id);h.now=5000-remaining;h.ledger.tick();if(remaining==50){assertEquals(50,h.lastLease);assertEquals(1,h.ledger.size());}else{assertEquals(0,h.ledger.size());assertEquals(1,h.storage);}}
    }
    @Test void sameViewerCapAndOtherViewerOwnerCleanupStayIndependent(){
        var h=new Hooks();UUID viewer=UUID.randomUUID();for(int i=0;i<64;i++)h.start(id(viewer));
        var rejected=id(viewer);assertFalse(h.ledger.begin(rejected));assertEquals(64,h.ledger.size(viewer));
        var second=id();h.start(second);h.ledger.disconnect(viewer);assertEquals(1,h.ledger.size());assertEquals(second,h.state(second).identity());
        h.ledger.stopOwner(second.owner());assertEquals(0,h.ledger.size());assertEquals(66,h.storage);
    }
    @Test void renewalRetirementDoesNotFallThroughToAppearanceSend(){
        var h=new Hooks();var id=id();h.start(id);h.ledger.desired(id,1,a(1));h.now=4000;
        h.onRenew=()->h.ledger.retired(id.viewer(),7,id.token());h.ledger.tick();assertEquals(0,h.sent.size());assertEquals(0,h.ledger.size());assertEquals(1,h.storage);
    }
    @Test void oneCleanupFailureStillCallsEveryOtherCleanupWithoutAffectingOtherOwner(){
        var h=new Hooks();var ids=new ArrayList<FreeTouchReleasedLedger.Identity>();for(int i=0;i<64;i++){var id=id();ids.add(id);h.start(id);}
        h.onStop=()->{throw new IllegalStateException("stop failure");};h.onStorage=()->{throw new IllegalStateException("storage failure");};
        h.ledger.stopOwner(ids.getFirst().owner());assertEquals(0,h.ledger.size());assertEquals(64,h.stops);assertEquals(64,h.storage);
    }
    @Test void randomFiniteFloatDomainPreservesEveryRawBitAndAllImmutableRecipeFields(){
        var random=new Random(0x5123);var base=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.MODEL_ROOT_COORDINATES,1D,Avatars.Parameter.PIVOT_X,-0D,Avatars.Parameter.NATIVE_FEATURES,1D),Avatars.RootAnchor.RIGHT_SHOULDER,37,"",3);
        for(int i=0;i<10000;i++){
            float axis=random.nextFloat()*8, angle=(random.nextFloat()*70)-35,motion=random.nextFloat()*25,damping=.5f+random.nextFloat()*.44999996f;
            var value=new MutableHumanoidAppearance((i&1)==0,i%3,(i&2)==0,axis,angle,motion,2+i%7,damping);
            var merged=value.merge(base);assertEquals(value,MutableHumanoidAppearance.from(merged));assertEquals(base.rootAnchor(),merged.rootAnchor());assertEquals(base.volumeMask(),merged.volumeMask());assertEquals(base.volumeScale(),merged.volumeScale());
            for(var p:Avatars.Parameter.values())if(!MutableHumanoidAppearance.PARAMETERS.contains(p)){assertEquals(base.parameters().containsKey(p),merged.parameters().containsKey(p));assertEquals(Double.doubleToRawLongBits(base.value(p)),Double.doubleToRawLongBits(merged.value(p)));}
            float[] expected={axis,angle,motion,damping};Avatars.Parameter[] keys={Avatars.Parameter.HAIR_AXIS,Avatars.Parameter.HAIR_ANGLE,Avatars.Parameter.HAIR_MOTION,Avatars.Parameter.HAIR_DAMPING};
            for(int j=0;j<4;j++)assertEquals(Float.floatToRawIntBits(expected[j]),Float.floatToRawIntBits((float)merged.value(keys[j])));
        }
    }
    @Test void delayedRenewalCompletionCannotPostponeNextRenewBeyondExistingStorageLease(){
        class LeaseHooks extends Hooks {
            long storageExpires=Long.MAX_VALUE;
            @Override public boolean valid(FreeTouchReleasedLedger.Identity id){return super.valid(id)&&now<storageExpires;}
            @Override public boolean renewStorage(FreeTouchReleasedLedger.Identity id,int lease){storageExpires=now+lease;return super.renewStorage(id,lease);}
        }
        var h=new LeaseHooks();var id=id();h.start(id);h.now=4000;
        h.onRenew=()->{h.onRenew=()->{};h.now=13_000;};h.ledger.tick();assertEquals(14_000,h.storageExpires);
        h.now=13_001;h.ledger.tick();assertTrue(h.storageExpires>14_000,"Renew from actual lease grant, not callback completion");
        h.now=14_000;h.ledger.tick();assertEquals(1,h.ledger.size());assertEquals(0,h.storage);
    }

}

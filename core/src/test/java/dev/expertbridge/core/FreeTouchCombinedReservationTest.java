package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Combined admission at the real live/released/transport-retiring service boundary. */
class FreeTouchCombinedReservationTest {
    static final ActionId OWNER = new ActionId("test:combined-reservation");
    record Prepared(UUID viewer, Avatars.Binding actor, Avatars.Binding target) {}
    record Started(Prepared prepared, UUID token) { UUID viewer(){return prepared.viewer();} }
    record Counts(int live,int released,int retiring) {int total(){return live+released+retiring;}}
    static Object field(Object object,String name){
        try{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
        catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    static Counts counts(ServerAvatarFreeTouches service){
        var released=(FreeTouchReleasedLedger)field(service,"released");
        return new Counts(((Map<?,?>)field(service,"grants")).size(),released==null?0:released.size(),((ExactRetirements)field(service,"retiring")).size());
    }
    static final class Fixture {
        boolean failStop=true;
        int sets,stops;
        final List<RuntimeException> errors=new ArrayList<>();
        final ServerAvatars avatars=new ServerAvatars(v->true,(v,p)->{},()->0);
        final String hash=avatars.registerProfile(OWNER,new Avatars.Profile("combined/base",Avatars.Mode.REPLACE,Set.of(),List.of(),
                new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1)));
        final ServerAvatarFreeTouches touches=new ServerAvatarFreeTouches(v->true,(v,p)->{
            var message=FreeTouchWire.decode(((Wire.FreeTouchData)Wire.decode(p)).payload());
            if(message instanceof FreeTouchWire.Set)sets++;
            if(message instanceof FreeTouchWire.Stop){stops++;if(failStop)throw new IllegalStateException("uncertain Stop");}
        },()->0,errors::add,avatars::ownedReady,new ServerAvatarFreeTouches.RetainedAvatars(){
            public boolean valid(FreeTouchReleasedLedger.Identity id){return avatars.retainedTouchReady(id.viewer(),id.epoch(),id.owner(),id.target());}
            public boolean accepts(FreeTouchReleasedLedger.Identity id,MutableHumanoidAppearance a){return avatars.retainedTouchAppearance(id.viewer(),id.epoch(),id.owner(),id.target(),a);}
            public boolean renew(FreeTouchReleasedLedger.Identity id,int lease){return valid(id)&&avatars.renew(id.viewer(),id.target().token(),lease);}
            public void unbind(FreeTouchReleasedLedger.Identity id){avatars.unbindRetained(id.viewer(),id.target().token());}
        });
        Prepared prepare(UUID viewer){
            avatars.negotiate(viewer,1,new Avatars.Support(Avatars.VERSION,EnumSet.allOf(Avatars.Capability.class)));
            touches.negotiate(viewer,1,AvatarFreeTouches.VERSION);
            var placement=new Avatars.Placement("minecraft:overworld",0,0,0,0,1);
            var actor=avatars.bind(viewer,viewer,OWNER,hash,10_000,placement);
            var target=avatars.bind(viewer,UUID.randomUUID(),OWNER,hash,10_000,placement);
            avatars.ready(viewer,new AvatarWire.Ready(1,actor));avatars.ready(viewer,new AvatarWire.Ready(1,target));
            return new Prepared(viewer,actor,target);
        }
        Started start(){return start(prepare(UUID.randomUUID()));}
        Started start(Prepared p){return new Started(p,touches.start(p.viewer(),OWNER,UUID.randomUUID(),new AvatarContacts.BindingRef(p.actor()),new AvatarContacts.BindingRef(p.target()),true,AvatarFreeTouches.Settings.DEFAULT,AvatarFreeTouches.State.IDLE,10_000,()->true));}
        void release(Started s){touches.release(s.viewer(),s.token());avatars.unbind(s.viewer(),s.prepared().actor().token());}
        void clearBindings(Prepared p){avatars.unbind(p.viewer(),p.actor().token());avatars.unbind(p.viewer(),p.target().token());}
        void terminal(Started s){touches.acknowledge(s.viewer(),new FreeTouchWire.VisualAck(1,s.token(),FreeTouchWire.VisualPhase.RETIRED,0));}
        void rejectNewAtFullBudget(){
            Prepared p=prepare(UUID.randomUUID());Counts before=counts(touches);int emitted=sets;
            IllegalStateException failure=assertThrows(IllegalStateException.class,()->start(p));
            assertEquals("Live and retiring identity budget",failure.getMessage());
            assertEquals(before,counts(touches));assertEquals(emitted,sets,"rejection must precede Set and authority installation");
            clearBindings(p);
        }
    }

    @Test void exact4095And4096IncludeReleasedAndRetiringWithoutDoubleCountingTransitions(){
        Fixture f=new Fixture();
        for(int i=0;i<2000;i++){
            Started s=f.start();assertThrows(IllegalStateException.class,()->f.touches.stop(s.viewer(),s.token()));f.clearBindings(s.prepared());
        }
        List<Started> released=new ArrayList<>();
        for(int i=0;i<2095;i++){Started s=f.start();f.release(s);released.add(s);}
        assertEquals(new Counts(0,2095,2000),counts(f.touches));assertEquals(4095,counts(f.touches).total());
        Started last=f.start();assertEquals(new Counts(1,2095,2000),counts(f.touches));f.rejectNewAtFullBudget();

        f.release(last);assertEquals(new Counts(0,2096,2000),counts(f.touches));f.rejectNewAtFullBudget();
        f.touches.release(last.viewer(),last.token());assertEquals(new Counts(0,2096,2000),counts(f.touches));
        f.terminal(last);assertEquals(new Counts(0,2095,2000),counts(f.touches));
        f.terminal(last);assertEquals(4095,counts(f.touches).total(),"duplicate terminal ACK must not free a second slot");
        f.start();assertEquals(new Counts(1,2095,2000),counts(f.touches));

        Started failed=released.getFirst();int stopped=f.stops;
        f.touches.stop(failed.viewer(),failed.token());
        assertEquals(new Counts(1,2094,2001),counts(f.touches),"released to failed Stop transfers one reservation, not zero or two");
        assertEquals(stopped+1,f.stops);assertFalse(f.errors.isEmpty());f.rejectNewAtFullBudget();
        f.touches.stop(failed.viewer(),failed.token());assertEquals(stopped+1,f.stops);assertEquals(4096,counts(f.touches).total());
        f.terminal(failed);assertEquals(4096,counts(f.touches).total(),"late terminal ACK cannot discard transport quarantine");

        f.failStop=false;Started accepted=released.get(1);f.touches.stop(accepted.viewer(),accepted.token());
        assertEquals(new Counts(1,2093,2001),counts(f.touches));assertEquals(4095,counts(f.touches).total());
        f.start();assertEquals(4096,counts(f.touches).total());f.rejectNewAtFullBudget();
    }

    @Test void pendingViewerIsQuarantinedBelowTheCombinedLimit(){
        Fixture f=new Fixture();Started old=f.start();
        assertThrows(IllegalStateException.class,()->f.touches.stop(old.viewer(),old.token()));f.clearBindings(old.prepared());
        Prepared replacement=f.prepare(old.viewer());int before=f.sets;
        var failure=assertThrows(IllegalStateException.class,()->f.start(replacement));
        assertEquals("Exact cleanup pending for viewer",failure.getMessage());assertEquals(before,f.sets);assertEquals(new Counts(0,0,1),counts(f.touches));
        f.start();assertEquals(new Counts(1,0,1),counts(f.touches));
    }

    @Test void nullRetainedLegacyConstructorKeepsExisting4096LivePlusPendingBound(){
        boolean[] fail={true};int[] sets={0};
        var service=new ServerAvatarFreeTouches(v->true,(v,p)->{
            var message=FreeTouchWire.decode(((Wire.FreeTouchData)Wire.decode(p)).payload());
            if(message instanceof FreeTouchWire.Set)sets[0]++;
            if(fail[0]&&message instanceof FreeTouchWire.Stop)throw new IllegalStateException("uncertain Stop");
        },()->0,error->{},(v,t,a,o,h,r)->true);
        assertNull(field(service,"released"));
        List<UUID> viewers=new ArrayList<>(),tokens=new ArrayList<>();
        for(int i=0;i<4096;i++){
            UUID viewer=UUID.randomUUID();service.negotiate(viewer,1,AvatarFreeTouches.VERSION);UUID token=startGrant(service,viewer);
            if(i==0)assertThrows(IllegalStateException.class,()->service.stop(viewer,token));
            else{viewers.add(viewer);tokens.add(token);}
            if(i==4094)assertEquals(new Counts(4094,0,1),counts(service));
        }
        assertEquals(new Counts(4095,0,1),counts(service));UUID fresh=UUID.randomUUID();service.negotiate(fresh,1,AvatarFreeTouches.VERSION);int before=sets[0];
        assertThrows(IllegalStateException.class,()->startGrant(service,fresh));assertEquals(before,sets[0]);
        fail[0]=false;service.release(viewers.getFirst(),tokens.getFirst());assertEquals(new Counts(4094,0,1),counts(service));
        assertNotNull(startGrant(service,fresh));assertEquals(new Counts(4095,0,1),counts(service));
    }
    static UUID startGrant(ServerAvatarFreeTouches service,UUID viewer){
        var actor=new AvatarContacts.BindingRef(UUID.randomUUID(),viewer,"a".repeat(64),1);
        var target=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);
        return service.start(viewer,OWNER,UUID.randomUUID(),actor,target,true,AvatarFreeTouches.Settings.DEFAULT,AvatarFreeTouches.State.IDLE,10_000,()->true);
    }
}

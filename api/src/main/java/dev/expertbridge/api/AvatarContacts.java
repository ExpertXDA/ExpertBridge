package dev.expertbridge.api;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Leased local contact presentation. The plugin retains consent and gameplay authority.
 * All calls and authorization callbacks run on the owning server thread. */
public interface AvatarContacts {
 int VERSION=4;
 record Snapshot(long sequence,float x,float y,boolean pressureHeld){
  public static final Snapshot ZERO=new Snapshot(0,0,0,false);
  public Snapshot{if(sequence<0)throw new IllegalArgumentException("Contact state sequence");range(x,-1,1);range(y,-1,1);}
 }
 record InputPolicy(int pressureButton,boolean guiScaleAware,double pointerGain) {
  public static final InputPolicy SOURCE=new InputPolicy(0,true,.012);
  public InputPolicy{if(pressureButton<0||pressureButton>7||!Double.isFinite(pointerGain)||pointerGain<.00001||pointerGain>.1)throw new IllegalArgumentException("Contact input policy");}
 }
 record BindingRef(UUID token,UUID actor,String hash,long revision) {
  public BindingRef {Objects.requireNonNull(token);Objects.requireNonNull(actor);Avatars.hash(hash);if(revision<1)throw new IllegalArgumentException("Contact binding revision");}
  public BindingRef(Avatars.Binding binding){this(binding.token(),binding.actor(),binding.profileHash(),binding.revision());}
 }
 /** Source skin/model pixels, normalized surface coordinates, and bounded deformation controls. */
 record Point(String bone,int mode,int face,boolean anchored,float anchorX,float anchorY,float anchorZ,
              float u,float v,float area,float radius,float depth,float reachLimit,ContactHeadProgram headProgram) {
  public Point(String bone,int mode,int face,boolean anchored,float anchorX,float anchorY,float anchorZ,float u,float v,float area,float radius,float depth,float reachLimit){this(bone,mode,face,anchored,anchorX,anchorY,anchorZ,u,v,area,radius,depth,reachLimit,ContactHeadProgram.NONE);}
  public Point withHeadProgram(ContactHeadProgram program){return new Point(bone,mode,face,anchored,anchorX,anchorY,anchorZ,u,v,area,radius,depth,reachLimit,program);}
  public Point {Objects.requireNonNull(headProgram);
   if(bone==null||!Set.of("head","chest","body","right_arm","right_forearm","left_arm","left_forearm","right_leg","right_shin","left_leg","left_shin","right_breast","left_breast").contains(bone)||mode<0||mode>1||face<0||face>3)throw new IllegalArgumentException("Contact surface");
   range(anchorX,-64,64);range(anchorY,-64,64);range(anchorZ,-64,64);range(u,0,1);range(v,0,1);range(area,4,64);range(radius,.5f,4);range(depth,0,.75f);range(reachLimit,10,180);
  }
 }
 record Grant(UUID token,UUID scene,ActionId owner,BindingRef actor,BindingRef target,long revision,
              int leaseMillis,float range,Point point,InputPolicy input,boolean inputEnabled,Snapshot snapshot) {
  public Grant(UUID token,UUID scene,ActionId owner,BindingRef actor,BindingRef target,long revision,int leaseMillis,float range,Point point,InputPolicy input){this(token,scene,owner,actor,target,revision,leaseMillis,range,point,input,true,Snapshot.ZERO);}
  public Grant(UUID token,UUID scene,ActionId owner,BindingRef actor,BindingRef target,long revision,int leaseMillis,float range,Point point){this(token,scene,owner,actor,target,revision,leaseMillis,range,point,InputPolicy.SOURCE);}
  public Grant {Objects.requireNonNull(snapshot);Objects.requireNonNull(input);Objects.requireNonNull(token);Objects.requireNonNull(scene);Objects.requireNonNull(owner);Objects.requireNonNull(actor);Objects.requireNonNull(target);Objects.requireNonNull(point);
   if(actor.actor().equals(target.actor())||actor.token().equals(target.token())||revision<1)throw new IllegalArgumentException("Contact participants/revision");lease(leaseMillis);AvatarContacts.range(range,.01f,6);}
 }
 record Intent(UUID viewer,UUID token,UUID scene,ActionId owner,long sequence,long frame,float x,float y,
               float weight,float pressureFade,float pressure,int heldFlags) {
  public Intent(UUID viewer,UUID token,UUID scene,ActionId owner,long sequence,long frame,float x,float y,float weight,float pressureFade,float pressure){this(viewer,token,scene,owner,sequence,frame,x,y,weight,pressureFade,pressure,0);}
  public Intent {held(heldFlags);Objects.requireNonNull(viewer);Objects.requireNonNull(token);Objects.requireNonNull(scene);Objects.requireNonNull(owner);intent(sequence,frame,x,y,weight,pressureFade,pressure);}
 }
 boolean supported(UUID viewer);
 /** Requires both owned profile bindings to be ready. The live authorization callback MUST check
  * consent/session, world, alive state and reach. False or failure revokes presentation immediately. */
 UUID start(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,
            float range,int leaseMillis,BooleanSupplier authorized);
 UUID start(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,
            float range,int leaseMillis,BooleanSupplier authorized);
 /** Seeds a new local pass from the authoritative saved cursor without subsequent server steering. */
 UUID start(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,Snapshot snapshot,float range,int leaseMillis,BooleanSupplier authorized);
 /** Read-only presentation for a recipient/observer. Never authorizes client input. */
 UUID observe(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,Snapshot snapshot,float range,int leaseMillis,BooleanSupplier authorized);
 /** Server-authoritative raw targets; receiver smooths on its existing frame clock. */
 boolean state(UUID viewer,UUID token,Snapshot snapshot);
 boolean update(UUID viewer,UUID token,Point point,int leaseMillis);
 /** Graceful source six-tick release; ongoing consent is still mandatory. */
 boolean release(UUID viewer,UUID token);
 void stop(UUID viewer,UUID token);
 void stopOwner(ActionId owner);
 Subscription onIntent(ActionId owner,Consumer<Intent> listener);
 /** Bit2 is raw configured pressure button. OPEN progress belongs to registered action events. */
 static void held(int flags){if((flags&~2)!=0)throw new IllegalArgumentException("Contact raw held flags");}
 static void lease(int millis){if(millis<50||millis>10000)throw new IllegalArgumentException("Contact lease 50..10000ms");}
 static void range(float value,float min,float max){if(!Float.isFinite(value)||value<min||value>max)throw new IllegalArgumentException("Contact numeric bound");}
 static void intent(long sequence,long frame,float x,float y,float weight,float fade,float pressure){
  if(sequence<1||frame<0)throw new IllegalArgumentException("Contact sequence/frame");range(x,-1,1);range(y,-1,1);range(weight,0,1);range(fade,0,1);range(pressure,0,1);
 }
}

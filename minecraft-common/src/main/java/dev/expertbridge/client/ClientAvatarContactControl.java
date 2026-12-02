package dev.expertbridge.client;

import dev.expertbridge.avatar.contact.*;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.avatar.model.BreastData;
import java.util.*;

/** Client-thread scene authority gate. Raw camera input cannot create a contact session.
 * A validated server scene grant must name both bound actors; all per-frame solving stays local. */
public final class ClientAvatarContactControl {
 public interface Authority {
  boolean binding(UUID actor,UUID token,long revision);
  boolean scene(String owner,UUID session,UUID actor,UUID target);
 }
 public record Grant(long epoch,String owner,UUID session,UUID actor,UUID target,UUID actorBinding,long actorRevision,
                     UUID targetBinding,long targetRevision,long revision,int leaseMillis,float range,ContactState.Point point,boolean inputEnabled) {
  public Grant(long epoch,String owner,UUID session,UUID actor,UUID target,UUID actorBinding,long actorRevision,UUID targetBinding,long targetRevision,long revision,int leaseMillis,float range,ContactState.Point point){this(epoch,owner,session,actor,target,actorBinding,actorRevision,targetBinding,targetRevision,revision,leaseMillis,range,point,true);}
  public Grant {
   Objects.requireNonNull(owner);Objects.requireNonNull(session);Objects.requireNonNull(actor);Objects.requireNonNull(target);Objects.requireNonNull(actorBinding);Objects.requireNonNull(targetBinding);Objects.requireNonNull(point);
   if(!owner.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||owner.length()>193||actor.equals(target)||actorBinding.equals(targetBinding)||epoch<0||actorRevision<1||targetRevision<1||revision<1||leaseMillis<50||leaseMillis>10000||!Float.isFinite(range)||range<=0||range>6)throw new IllegalArgumentException("Contact grant bounds");
  }
 }
 public record Intent(long epoch,String owner,UUID session,long sequence,long frame,float x,float y,float weight,float pressureFade,float pressure) {
  public Intent {Objects.requireNonNull(owner);Objects.requireNonNull(session);if(sequence<1||frame<0)throw new IllegalArgumentException("Contact sequence");for(float v:new float[]{x,y,weight,pressureFade,pressure})if(!Float.isFinite(v))throw new IllegalArgumentException("Contact input");if(Math.abs(x)>1||Math.abs(y)>1||weight<0||weight>1||pressureFade<0||pressureFade>1||pressure<0||pressure>1)throw new IllegalArgumentException("Contact input bounds");}
 }
 /** Inputs copied when published; exact geometry/neutral shoulders are from this frozen frame. */
 public static final class FrameInput {
  final ClientDeformableAvatarFrame frame;final ContactActor actor;final SceneTouchSurface surface;final ContactGuards guards;
  final Vector3d position;final float scale;final BreastData data;final boolean visible;final double tick;
  public FrameInput(ClientDeformableAvatarFrame frame,Map<String,BoneTransform> authored,Vector3dc position,float yaw,boolean slim,
                    Matrix4fc world,float scale,float armWidth,float armDepth,BreastData data,boolean visible,double tick){
   this.frame=Objects.requireNonNull(frame);if(!Double.isFinite(tick)||position==null||!position.isFinite()||!Float.isFinite(scale)||scale<.05f||scale>16)throw new IllegalArgumentException("Contact frame inputs");
   this.actor=ClientAvatarContactFrame.actor(frame,authored,position,yaw,slim);this.position=new Vector3d(position);this.scale=scale;this.visible=visible;this.tick=tick;
   var body=frame.body();this.surface=ClientAvatarContactFrame.surface(frame,new Matrix4f(world),body.rightVolume(),body.leftVolume(),262144);
   this.guards=ClientAvatarContactFrame.guards(frame,armWidth,armDepth);
   this.data=new BreastData();if(data!=null){this.data.physics=data.physics;this.data.bounce=data.bounce;}else this.data.physics=false;
  }
 }
 private static final class Session {
  Grant grant;long expires,sequence,lastIntentFrame=-1,solved=-1;ContactState state;ContactOutput output;
  final SceneTouchMotion motion=new SceneTouchMotion();float cursorX,cursorY;boolean pressureHeld;long releaseTick=-1,stateSequence=-1;
  final SceneTouchRuntime runtime=new SceneTouchRuntime();Session(Grant g,long now){grant=g;expires=now+g.leaseMillis();}
 }
 private static final Map<UUID,Session> sessions=new LinkedHashMap<>();
 private static final Map<UUID,FrameInput> frames=new HashMap<>();
 private static long epoch=-1,now;private static boolean ready,focus;private static Authority authority;
 private ClientAvatarContactControl(){}
 /** Called by lifecycle before any rendering/input. Focus loss invalidates grants, never auto-resumes. */
 public static void tick(long currentEpoch,long monotonicMillis,boolean focused,boolean connected,Authority verifier){
  if(monotonicMillis<0||monotonicMillis<now||epoch!=currentEpoch||!connected){reset();}
  epoch=currentEpoch;now=monotonicMillis;focus=focused;ready=connected&&currentEpoch>=0;authority=verifier;
  if(!ready||verifier==null){reset();return;}
  sessions.values().removeIf(s->{boolean stop=s.expires<=now||!authorized(s.grant)||s.grant.inputEnabled()&&!focused;if(stop)s.runtime.reset();return stop;});
  retainFrames();
 }
 private static boolean authorized(Grant g){return authority!=null&&authority.binding(g.actor(),g.actorBinding(),g.actorRevision())&&authority.binding(g.target(),g.targetBinding(),g.targetRevision())&&authority.scene(g.owner(),g.session(),g.actor(),g.target());}
 /** Only call from a verified scene-owned grant decoder/controller, never from mouse callbacks. */
 public static boolean grant(Grant grant){
  if(!ready||grant.inputEnabled()&&!focus||grant.epoch()!=epoch||!authorized(grant))return false;
  Session old=sessions.get(grant.session());
  if(old!=null){if(old.releaseTick!=-1)return false;Grant g=old.grant;if(grant.revision()<=g.revision()||!sameIdentity(g,grant))return false;if(!samePoint(g.point(),grant.point())){ContactState prior=old.state;old.runtime.reset();old.output=null;old.solved=-1;old.state=new ContactState(grant.point(),prior.x,prior.y,prior.weight,prior.pressureFade,prior.pressureAmount);}old.grant=grant;old.expires=now+grant.leaseMillis();return true;}
  if(sessions.size()>=16)return false;
  for(Session s:sessions.values())if(overlaps(s.grant,grant))return false;
  Session fresh=new Session(grant,now);fresh.state=new ContactState(grant.point(),0,0,0,1,0);sessions.put(grant.session(),fresh);return true;
 }
 private static boolean sameIdentity(Grant a,Grant b){return a.inputEnabled()==b.inputEnabled()&&a.owner().equals(b.owner())&&a.actor().equals(b.actor())&&a.target().equals(b.target())&&a.actorBinding().equals(b.actorBinding())&&a.targetBinding().equals(b.targetBinding())&&a.actorRevision()==b.actorRevision()&&a.targetRevision()==b.targetRevision();}
 private static boolean samePoint(ContactState.Point a,ContactState.Point b){return a.bone.equals(b.bone)&&a.mode==b.mode&&a.face==b.face&&a.anchored==b.anchored&&a.anchorX==b.anchorX&&a.anchorY==b.anchorY&&a.anchorZ==b.anchorZ&&a.u==b.u&&a.v==b.v&&a.area==b.area&&a.radius==b.radius&&a.depth==b.depth&&a.reachLimit==b.reachLimit;}
 private static boolean overlaps(Grant a,Grant b){return a.actor().equals(b.actor())||a.actor().equals(b.target())||a.target().equals(b.actor())||a.target().equals(b.target());}
 public static boolean intent(Intent intent){
  Session s=sessions.get(intent.session());if(!ready||s==null||!s.grant.inputEnabled()||s.expires<=now||intent.epoch()!=epoch||!s.grant.owner().equals(intent.owner())||!authorized(s.grant)||intent.sequence()<=s.sequence||intent.frame()<s.lastIntentFrame)return false;
  FrameInput actor=frames.get(s.grant.actor()),target=frames.get(s.grant.target());
  if(actor==null||target==null||actor.frame.generation()!=intent.frame()||target.frame.generation()!=intent.frame())return false;
  s.sequence=intent.sequence();s.lastIntentFrame=intent.frame();s.state=new ContactState(s.grant.point(),intent.x(),intent.y(),intent.weight(),intent.pressureFade(),intent.pressure());solve(s);return true;
 }
 /** Pointer deltas can only modify an already explicitly granted scene. */
 public static boolean pointer(UUID localActor,double dx,double dy,float pressure){return pointer(localActor,dx,dy,pressure,1,.012,true);}
 public static boolean pointer(UUID localActor,double dx,double dy,float pressure,double guiScale,double gain,boolean scaleAware){
  if(!ready||!focus||!Double.isFinite(dx)||!Double.isFinite(dy)||Math.abs(dx)>1000000||Math.abs(dy)>1000000||!Double.isFinite(guiScale)||guiScale<.25||guiScale>16||!Double.isFinite(gain)||gain<.00001||gain>.1||!Float.isFinite(pressure)||pressure<0||pressure>1)return false;
  for(Session s:sessions.values())if(s.grant.inputEnabled()&&s.grant.actor().equals(localActor)&&s.expires>now&&authorized(s.grant)){
   s.cursorX=ContactPointerMath.move(s.cursorX,dx,guiScale,gain,scaleAware);s.cursorY=ContactPointerMath.move(s.cursorY,dy,guiScale,gain,scaleAware);s.pressureHeld=pressure>0;return true;
  }return false;
 }
 public static Intent sample(UUID token,long sequence){Session s=sessions.get(token);if(s==null||!s.grant.inputEnabled()||s.solved<0||s.state==null||!ready||s.expires<=now)return null;var p=s.state;return new Intent(epoch,s.grant.owner(),token,sequence,s.solved,s.cursorX,s.cursorY,p.weight,p.pressureFade,p.pressureAmount);}
 public static int held(UUID token){Session s=sessions.get(token);return s!=null&&s.pressureHeld?2:0;}
 public static boolean seed(UUID token,long sequence,float x,float y,boolean pressed){Session s=sessions.get(token);if(s==null||s.solved>=0||sequence<0)return false;return raw(s,sequence,x,y,pressed);}
 public static boolean remote(UUID token,long sequence,float x,float y,boolean pressed){Session s=sessions.get(token);if(!ready||s==null||s.grant.inputEnabled()||s.releaseTick!=-1||!authorized(s.grant)||s.expires<=now)return false;return raw(s,sequence,x,y,pressed);}
 private static boolean raw(Session s,long sequence,float x,float y,boolean pressed){if(sequence<=s.stateSequence||!Float.isFinite(x)||!Float.isFinite(y)||Math.abs(x)>1||Math.abs(y)>1)return false;s.stateSequence=sequence;s.cursorX=x;s.cursorY=y;s.pressureHeld=pressed;return true;}
 public static boolean interested(UUID actor){for(Session s:sessions.values())if(s.grant.actor().equals(actor)||s.grant.target().equals(actor))return true;return false;}
 public static void frame(UUID actor,FrameInput input){
  if(!ready||!interested(actor))return;FrameInput old=frames.get(actor);if(old!=null&&(input.frame.generation()<old.frame.generation()||input.tick<old.tick)){stopActor(actor);return;}
  frames.put(actor,input);for(Session s:new ArrayList<>(sessions.values()))if(s.grant.actor().equals(actor)||s.grant.target().equals(actor))solve(s);
 }
 private static void solve(Session s){
  if(s.state==null||s.expires<=now||!authorized(s.grant))return;
  FrameInput a=frames.get(s.grant.actor()),t=frames.get(s.grant.target());if(a==null||t==null||a.frame.generation()!=t.frame.generation()||a.frame.generation()<=s.solved)return;
  if(a.position.distanceSquared(t.position)>s.grant.range()*s.grant.range()){stop(s.grant.owner(),s.grant.session());return;}
  try{ if(s.releaseTick==-2)s.releaseTick=(long)a.tick;s.motion.advance(a.tick,s.cursorX,s.cursorY,s.pressureHeld,s.releaseTick);s.state=new ContactState(s.grant.point(),s.motion.x,s.motion.y,s.motion.weight,s.motion.pressureFade,s.motion.pressureAmount);s.runtime.guards(t.guards);Map<String,BoneTransform> pose=s.runtime.update(s.state,a.tick,a.actor,t.surface,t.position,t.scale,t.data,t.visible);
   s.output=new ContactOutput(a.frame.generation(),pose,s.runtime,1,s.grant.target().hashCode(),s.grant.point().headProgram);s.solved=a.frame.generation();if(s.releaseTick>=0&&s.motion.weight<=0)stop(s.grant.owner(),s.grant.session());
  }catch(IllegalArgumentException invalid){stop(s.grant.owner(),s.grant.session());}
 }
 /** Actor-only pose override. Never applies the actor arm pose to the target. */
 public static ContactOutput pose(UUID actor,long generation){for(Session s:sessions.values())if(s.grant.actor().equals(actor)&&usable(s,generation))return s.output;return null;}
 /** Target-only deformation/reaction. A submitted source frame is never changed. */
 public static ContactOutput deformation(UUID target,long generation){for(Session s:sessions.values())if(s.grant.target().equals(target)&&usable(s,generation))return s.output;return null;}
 private static boolean usable(Session s,long generation){return ready&&s.expires>now&&authorized(s.grant)&&s.output!=null&&s.output.sourceGeneration()<generation&&generation-s.output.sourceGeneration()<=2;}
 public static boolean release(UUID token){Session s=sessions.get(token);if(s==null||s.releaseTick!=-1||!ready||!authorized(s.grant))return false;FrameInput source=frames.get(s.grant.actor());s.releaseTick=source==null?-2:(long)source.tick;s.expires=now+1000;return true;}
 public static void stop(String owner,UUID session){Session s=sessions.get(session);if(s!=null&&s.grant.owner().equals(owner)){s.runtime.reset();sessions.remove(session);retainFrames();}}
 public static void stopOwner(String owner){for(Session s:new ArrayList<>(sessions.values()))if(s.grant.owner().equals(owner))stop(owner,s.grant.session());}
 public static void stopActor(UUID actor){for(Session s:new ArrayList<>(sessions.values()))if(s.grant.actor().equals(actor)||s.grant.target().equals(actor))stop(s.grant.owner(),s.grant.session());}
 private static void retainFrames(){frames.keySet().removeIf(id->!interested(id));}
 public static void reset(){for(Session s:sessions.values())s.runtime.reset();sessions.clear();frames.clear();ready=false;authority=null;}
 static int sessionCount(){return sessions.size();}
}

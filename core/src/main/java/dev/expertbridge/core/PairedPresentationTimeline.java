package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.util.*;
/** Pure presentation history. One terminal instance per exact grant identity; caller validates authority/eligibility.
 * No animation age, lease, Ready, camera, collision or entity mutation. Returned sample must be frozen once per outer frame. */
public final class PairedPresentationTimeline implements AutoCloseable {
 public record Key(long epoch,String world,UUID token,UUID scene,ActionId owner,AvatarContacts.BindingRef leader,AvatarContacts.BindingRef follower,AvatarConstraints.Kind kind,AvatarConstraints.Point from,float fromYaw){
  public Key {Objects.requireNonNull(world);Objects.requireNonNull(token);Objects.requireNonNull(scene);Objects.requireNonNull(owner);Objects.requireNonNull(leader);Objects.requireNonNull(follower);Objects.requireNonNull(kind);Objects.requireNonNull(from);if(world.isBlank()||world.length()>256||!Float.isFinite(fromYaw))throw new IllegalArgumentException("Presentation identity");}
  public static Key of(long epoch,String world,AvatarConstraints.Grant g){return new Key(epoch,world,g.token(),g.scene(),g.owner(),g.leader(),g.follower(),g.kind(),g.from(),g.fromYaw());}
 }
 public record Presented(AvatarConstraints.Point leader,float leaderHeading,AvatarConstraints.Point follower,float heading,double distance,float speed,long actualLagMs,boolean warmed){
  public Presented {Objects.requireNonNull(leader);Objects.requireNonNull(follower);if(!Float.isFinite(leaderHeading)||Math.abs(leaderHeading)>1e9||!Float.isFinite(heading)||Math.abs(heading)>1e9||!Double.isFinite(distance)||distance<0||distance>1e12||!Float.isFinite(speed)||speed<0||speed>1||actualLagMs<0||actualLagMs>500)throw new IllegalArgumentException("Presented tuple bounds");}
 }
 private record Value(AvatarConstraints.Point leader,float leaderHeading,AvatarConstraints.Point follower,float heading,double distance,float speed){
  static Value of(AvatarConstraints.State s,PairedPresentationSnapshot pair){var r=pair.roots();return new Value(r.leader(),r.leaderHeading(),r.follower(),r.followerHeading(),s.distance(),s.speed());}
  static Value of(Presented p){return new Value(p.leader(),p.leaderHeading(),p.follower(),p.heading(),p.distance(),p.speed());}
 }
 private enum Provenance { RECEIVED_GRANT, ACTUAL_PRESENTATION_BASELINE }
 private record Entry(long at,Value state,Provenance provenance){}
 private static final int CAPACITY=16;
 private final Key key;private final PeerPresentationPolicy policy;private final ArrayDeque<Entry> history=new ArrayDeque<>();
 private boolean closed,activated;private long sourceTime=-1;private long revision,lastQuery=Long.MIN_VALUE,lastTarget=Long.MIN_VALUE;
 public PairedPresentationTimeline(Key key,PeerPresentationPolicy policy){this.key=Objects.requireNonNull(key);this.policy=Objects.requireNonNull(policy);}
 public boolean offer(Key incoming,long nextRevision,long receiveMs,AvatarConstraints.State state,PairedPresentationSnapshot pair){
  Objects.requireNonNull(state);Objects.requireNonNull(pair);if(!pair.matches(state)||pair.sampledAtMillis()<sourceTime)return false;if(closed||!key.equals(incoming)||nextRevision<=revision||nextRevision<1)return false;
  sourceTime=pair.sampledAtMillis();Entry last=history.peekLast();if(last!=null&&receiveMs<last.at){close();return false;}
  // A grant with no elapsed receive-time cannot displace the actual first-frame baseline.
  // Its revision is consumed without inventing a future timestamp or an interpolation interval.
  if(last!=null&&receiveMs==last.at&&last.provenance==Provenance.ACTUAL_PRESENTATION_BASELINE){revision=nextRevision;return true;}
  if(last!=null&&receiveMs==last.at)history.removeLast();
  if(history.size()==CAPACITY)history.removeFirst();history.addLast(new Entry(receiveMs,Value.of(state,pair),Provenance.RECEIVED_GRANT));revision=nextRevision;return true;
 }
 /** Once, at the first eligible render frame: observed strict presentation, NOT a received grant.
  * Drops older presentation history but retains the already accepted revision fence. Does not grant authority.
  * Caller freezes both actual strict roots in this exact tuple at one monotonic instant; activation must not affect control.
  */
 public boolean activate(long nowMs,Presented actualBaseline){
  Objects.requireNonNull(actualBaseline);
  if(closed||activated||policy.mode()==PeerPresentationPolicy.Mode.STRICT||revision<1||history.isEmpty())return false;
  if(actualBaseline.actualLagMs()!=0||actualBaseline.warmed())return false;
  if(nowMs<history.peekLast().at||lastQuery!=Long.MIN_VALUE&&nowMs<lastQuery)return false;
  history.clear();history.addLast(new Entry(nowMs,Value.of(actualBaseline),Provenance.ACTUAL_PRESENTATION_BASELINE));
  activated=true;lastQuery=nowMs;lastTarget=nowMs;return true;
 }
 /** null means STRICT/fail-closed fallback, not a resource or gameplay failure. Caller must still validate current authority. */
 public Presented sample(long nowMs){
  if(closed||policy.mode()==PeerPresentationPolicy.Mode.STRICT||history.isEmpty())return null;
  if(lastQuery!=Long.MIN_VALUE&&nowMs<lastQuery){close();return null;}lastQuery=nowMs;
  Entry first=history.peekFirst(),last=history.peekLast();double newestAge=(double)nowMs-last.at;
  if(newestAge<0||newestAge>policy.maxLagMs())return null;
  double desired=(double)nowMs-policy.maxLagMs();long target=(long)Math.max(first.at,Math.min(last.at,desired));
  if(lastTarget!=Long.MIN_VALUE)target=Math.max(lastTarget,target);
  target=Math.min(last.at,target);lastTarget=target;
  double lag=(double)nowMs-target;if(lag<0||lag>policy.maxLagMs())return null;
  Entry left=first,right=first;for(Entry e:history){if(e.at<=target)left=e;right=e;if(e.at>=target)break;}
  double f=right.at==left.at?0:Math.max(0,Math.min(1,((double)target-left.at)/((double)right.at-left.at)));
  var a=left.state;var b=right.state;var p=a.follower();var q=b.follower();double turn=((b.heading()-a.heading())%360+540)%360-180;
  var ap=a.leader();var bp=b.leader();double leaderTurn=((b.leaderHeading()-a.leaderHeading())%360+540)%360-180;
  return new Presented(new AvatarConstraints.Point(ap.x()+(bp.x()-ap.x())*f,ap.y()+(bp.y()-ap.y())*f,ap.z()+(bp.z()-ap.z())*f),(float)(a.leaderHeading()+leaderTurn*f),new AvatarConstraints.Point(p.x()+(q.x()-p.x())*f,p.y()+(q.y()-p.y())*f,p.z()+(q.z()-p.z())*f),(float)(a.heading()+turn*f),a.distance()+(b.distance()-a.distance())*f,(float)(a.speed()+(b.speed()-a.speed())*f),(long)lag,history.size()>=2);
 }
 public int retainedSamples(){return history.size();}
 public void close(){closed=true;history.clear();}
}

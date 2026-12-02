package dev.expertbridge.client;
import java.util.Objects;
import java.util.UUID;
/** HELD pure presentation experiment, no authority writes or production callsites. */
public final class RelativePairSampler {
 public record V(double x,double y,double z){public V{if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||Math.abs(x)>60000000||Math.abs(y)>60000000||Math.abs(z)>60000000)throw new IllegalArgumentException("bounded finite point");} V add(V b){return new V(x+b.x,y+b.y,z+b.z);} V sub(V b){return new V(x-b.x,y-b.y,z-b.z);} V lerp(V b,double t){return new V(x+(b.x-x)*t,y+(b.y-y)*t,z+(b.z-z)*t);} double squared(){return x*x+y*y+z*z;}}
 // Exact reference from GRANT, not a refreshed current binding revision. Adapter checks >= minRevision.
 public record Binding(UUID token,UUID actor,String hash,long minRevision){public Binding{Objects.requireNonNull(token);Objects.requireNonNull(actor);if(hash==null||!hash.matches("[0-9a-f]{64}")||minRevision<1)throw new IllegalArgumentException("binding");}}
 public record Identity(long epoch,UUID scene,UUID token,Binding leader,Binding follower){public Identity{if(epoch<=0)throw new IllegalArgumentException();Objects.requireNonNull(scene);Objects.requireNonNull(token);Objects.requireNonNull(leader);Objects.requireNonNull(follower);if(leader.actor.equals(follower.actor))throw new IllegalArgumentException();}}
 // PairedPresentationSnapshot-derived roots; sampledAt is provenance, never a client clock.
 public record Sample(Identity identity,long revision,long receivedMillis,long sampledAtMillis,V leader,V follower){public Sample{Objects.requireNonNull(identity);Objects.requireNonNull(leader);Objects.requireNonNull(follower);if(revision<1||receivedMillis<0||sampledAtMillis<0)throw new IllegalArgumentException();}}
 public record Gate(boolean negotiatedRelative,boolean handHold,boolean bindingActive,boolean exactSceneCapture,boolean competingContact,boolean competingFreeTouch,boolean competingAction,UUID localViewer,double entryAge){boolean allows(Identity id){return negotiatedRelative&&handHold&&bindingActive&&exactSceneCapture&&!competingContact&&!competingFreeTouch&&!competingAction&&id.leader.actor.equals(localViewer)&&Double.isFinite(entryAge)&&entryAge>=12;}}
 public interface Collision{boolean clearLoadedSweep(V strictFollower,V proposedFollower);}
 public record Frame(V leader,float leaderHeading,V follower,float followerHeading){}
 private final long settleMillis,maxAgeMillis;private final double capSquared;
 private Identity identity;private Object world;private Sample sample;private V from,to;private long transitionAt,generation,frameOrdinal=Long.MIN_VALUE,lastClock=-1;private Frame frozen;private boolean frameSeen,evaluating,presented;
 public RelativePairSampler(){this(100,300,.75);}
 public RelativePairSampler(long settle,long age,double cap){if(settle<1||settle>250||age<settle||age>1000||!Double.isFinite(cap)||cap<=0||cap>.75)throw new IllegalArgumentException();settleMillis=settle;maxAgeMillis=age;capSquared=cap*cap;}
 public void begin(Identity id,Object w){invalidate();identity=Objects.requireNonNull(id);world=Objects.requireNonNull(w);}
 public void invalidate(){generation++;identity=null;world=null;sample=null;from=to=null;frozen=null;presented=false;frameSeen=false;frameOrdinal=Long.MIN_VALUE;lastClock=-1;}
 public void stop(Identity id){if(Objects.equals(identity,id))invalidate();}
 public boolean accept(Sample next,Object w){Objects.requireNonNull(next);if(identity==null||w!=world||!identity.equals(next.identity)||next.receivedMillis<lastClock||sample!=null&&(next.revision<=sample.revision||next.receivedMillis<sample.receivedMillis))return false;
  V residual;try{residual=next.follower.sub(next.leader);}catch(IllegalArgumentException e){return false;}
  if(from!=null){from=offset(next.receivedMillis);transitionAt=next.receivedMillis;}to=residual;sample=next;lastClock=next.receivedMillis;generation++;return true;}
 private V offset(long now){double t=Math.max(0,Math.min(1,(now-transitionAt)/(double)settleMillis));return from.lerp(to,t);}
 public Frame frame(long ordinal,long now,Object w,Identity current,Gate gate,V leader,float leaderYaw,V strict,float followerYaw,Collision collision){
  if(evaluating){invalidate();return null;}
  if(identity==null||w!=world||!identity.equals(current)||gate==null||!gate.allows(identity)){invalidate();return null;}
  if(frameSeen&&ordinal<frameOrdinal){invalidate();return null;}
  // Revocation checked above. Both successful and null frames are immutable despite mid-frame receipts.
  if(frameSeen&&ordinal==frameOrdinal)return frozen;
  boolean wasPresented=presented;presented=false;frameSeen=true;frameOrdinal=ordinal;frozen=null;
  if(now<0||now<lastClock){invalidate();return null;}lastClock=now;
  if(sample==null||now-sample.receivedMillis>maxAgeMillis||leader==null||strict==null||!Float.isFinite(leaderYaw)||!Float.isFinite(followerYaw)||collision==null)return null;
  V proposed;try{if(!wasPresented||from==null){from=strict.sub(leader);transitionAt=now;}proposed=leader.add(offset(now));if(proposed.sub(strict).squared()>capSquared)return null;}catch(IllegalArgumentException e){return null;}
  long retained=generation;Identity oldId=identity;Object oldWorld=world;Sample oldSample=sample;boolean clear;
  evaluating=true;
  try{clear=collision.clearLoadedSweep(strict,proposed);}catch(RuntimeException e){invalidate();return null;}catch(Error e){invalidate();throw e;}finally{evaluating=false;}
  if(generation!=retained||frameOrdinal!=ordinal||lastClock!=now||identity!=oldId||world!=oldWorld||sample!=oldSample||!clear)return null;
  presented=true;return frozen=new Frame(leader,leaderYaw,proposed,followerYaw);
 }
}


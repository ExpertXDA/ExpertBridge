package dev.expertbridge.core;
public final class PhysicsWriteChecks {
 static int checks;
 static void check(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
 static final class Actor {boolean p,g;Actor(boolean p,boolean g){this.p=p;this.g=g;}}
 static final class Flags implements LocalActorPhysicsLease.Flags<Actor>{int pr,pw,gr,gw;Runnable gravityRead;public boolean noPhysics(Actor a){pr++;return a.p;}public boolean noGravity(Actor a){gr++;if(gravityRead!=null){var f=gravityRead;gravityRead=null;f.run();}return a.g;}public void noPhysics(Actor a,boolean v){pw++;a.p=v;}public void noGravity(Actor a,boolean v){gw++;a.g=v;}}
 public static void main(String[]args){
  for(boolean initialP:new boolean[]{false,true})for(boolean initialG:new boolean[]{false,true}){
   var a=new Actor(initialP,initialG);var f=new Flags();var l=new LocalActorPhysicsLease<Actor>(f);l.begin(a,true,true);int read=f.pr,write=f.pw;l.releaseForPhysicsWrite(a);check(!l.active());check(f.pr==read&&f.pw==write);check(a.p);check(a.g==initialG);a.p=true;check(a.p);l.release(a);check(a.p&&a.g==initialG);
  }
  // Foreign/current-null actor never restores either flag.
  for(boolean foreign:new boolean[]{false,true}){var a=new Actor(false,false);var f=new Flags();var l=new LocalActorPhysicsLease<Actor>(f);l.begin(a);int gr=f.gr,gw=f.gw;l.releaseForPhysicsWrite(foreign?new Actor(false,false):null);check(!l.active());check(a.p&&a.g);check(f.gr==gr&&f.gw==gw);}
  // Observable external writes remain unchanged.
  for(boolean changeP:new boolean[]{false,true})for(boolean changeG:new boolean[]{false,true}){var a=new Actor(false,false);var f=new Flags();var l=new LocalActorPhysicsLease<Actor>(f);l.begin(a);if(changeP)a.p=false;if(changeG)a.g=false;int pr=f.pr,pw=f.pw,gw=f.gw;l.releaseForPhysicsWrite(a);check(a.p==!changeP);check(!a.g);check(f.pr==pr&&f.pw==pw);check(f.gw==gw+(changeG?0:1));}
  // Legacy Stop restores matching fields; new relinquish permits replacement.
  var a=new Actor(false,false);var f=new Flags();var l=new LocalActorPhysicsLease<Actor>(f);l.begin(a);l.release(a);check(!a.p&&!a.g&&!l.active());l.begin(a);l.releaseForPhysicsWrite(a);a.p=true;l.begin(a,false,true);check(l.owns(a));l.release(a);check(a.p&&!a.g);int gw=f.gw;l.releaseForPhysicsWrite(a);check(f.gw==gw);
  // Reentrant getter cannot restore over an active replacement lease.
  l.begin(a);final var reentrantLease=l;final var reentrantActor=a;f.gravityRead=()->reentrantLease.begin(reentrantActor,false,true);gw=f.gw;l.releaseForPhysicsWrite(a);check(l.active());check(!a.p&&a.g);check(f.gw==gw+1);l.release(a);
  // Expiry is caller policy; same retained actor follows identical release contract.
  a=new Actor(false,false);f=new Flags();l=new LocalActorPhysicsLease<Actor>(f);l.begin(a);l.releaseForPhysicsWrite(a);check(a.p&&!a.g&&!l.active());
  System.out.println("PASS PhysicsWriteChecks="+checks);
 }
}


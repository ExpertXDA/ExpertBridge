package dev.expertbridge.core;
public class PhysicsWriteABAChecks {
 static class A{boolean p,g;}
 static class F implements LocalActorPhysicsLease.Flags<A>{Runnable callback;int writes;public boolean noPhysics(A a){return a.p;}public void noPhysics(A a,boolean v){a.p=v;}public boolean noGravity(A a){boolean value=a.g;if(callback!=null){var c=callback;callback=null;c.run();}return value;}public void noGravity(A a,boolean v){writes++;a.g=v;}}
 public static void main(String[]args){boolean old=args.length>0;var a=new A();var f=new F();var lease=new LocalActorPhysicsLease<A>(f);lease.begin(a);f.callback=()->{lease.begin(a,true,true);lease.release(a);};int writes=f.writes;lease.releaseForPhysicsWrite(a);boolean protectedValue=a.g&&f.writes==writes+2&&!lease.active();if(old){if(protectedValue)throw new AssertionError("old unexpectedly protected");System.out.println("EXPECTED_FAIL old ABA stale gravity write reproduced");}else{if(!protectedValue)throw new AssertionError("ABA stale restore");System.out.println("PASS ABA generation fence");}}
}

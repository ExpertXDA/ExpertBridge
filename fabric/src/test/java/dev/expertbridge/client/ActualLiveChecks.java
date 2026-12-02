package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.avatar.peer.Vec3d;
import java.util.*;import java.lang.reflect.*;
public final class ActualLiveChecks {
 static Class<?> type;static Object live;static int checks;
 static void put(String n,Object v)throws Exception{var f=type.getDeclaredField(n);f.setAccessible(true);f.set(live,v);}
 static Object call(String n,double t)throws Exception{var m=type.getDeclaredMethod(n,double.class);m.setAccessible(true);return m.invoke(live,t);}
 static void ok(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
 static AvatarConstraints.Grant grant(AvatarConstraints.Kind kind,float yaw){return new AvatarConstraints.Grant(UUID.randomUUID(),UUID.randomUUID(),new ActionId("qa:clock"),new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"0".repeat(64),1),new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"0".repeat(64),1),kind,new AvatarConstraints.Point(0,0,0),0,1,1000,new AvatarConstraints.State(20,yaw,6,.5f,new AvatarConstraints.Point(10,20,30)));}
 public static void main(String[] args)throws Exception{
  // Initializing the static nested class does not initialize its enclosing class.
  type=Class.forName("dev.expertbridge.client.ClientAvatarPeerControl$Live");var c=type.getDeclaredConstructor();c.setAccessible(true);live=c.newInstance();
  for(var k:AvatarConstraints.Kind.values()){
   var g=grant(k,10);put("grant",g);put("at",20D);put("from",new Vec3d(0,0,0));put("to",new Vec3d(10,20,30));put("oldYaw",350f);put("oldDistance",2D);
   ok((float)call("weight",19)==0);ok((float)call("weight",20)==0);ok((float)call("weight",21)==.5f);ok((float)call("weight",22)==1);ok((float)call("weight",28.1)==1);
   Vec3d p=(Vec3d)call("position",21);ok(p.x==5&&p.y==10&&p.z==15);p=(Vec3d)call("position",22);ok(p.x==10&&p.y==20&&p.z==30);
   ok((float)call("yaw",22)==370);ok((double)call("distance",21)==4);ok((double)call("distance",22)==6);ok(g.state().heading()==10);
   put("oldYaw",-170f);put("grant",grant(k,170));ok((float)call("yaw",22)==-190);
   put("oldYaw",45f);put("grant",grant(k,45));ok((float)call("yaw",22)==45);
   put("oldYaw",710f);put("grant",grant(k,10));ok((float)call("yaw",22)==730);
  }System.out.println("PASS "+checks+" actual nested Live checks; no outer initialization/runtime lifecycle");
 }
}

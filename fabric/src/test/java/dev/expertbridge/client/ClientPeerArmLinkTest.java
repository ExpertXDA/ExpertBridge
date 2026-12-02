package dev.expertbridge.client;
import dev.expertbridge.api.PeerPoseProgram;
import dev.expertbridge.avatar.peer.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientPeerArmLinkTest {
 @Test void dataSelectedReferencesMatchPreviouslyAuthoredConstraint(){
  var a=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.RIGHT,-12,0,12,-12,0,0);var b=new PeerPoseProgram.ArmReference(PeerPoseProgram.Side.LEFT,-12,0,-12,-12,0,0);var link=new PeerPoseProgram.ArmLink(a,b,12);
  for(boolean as:List.of(false,true))for(boolean bs:List.of(false,true))for(float yaw:List.of(-120f,0f,73f))for(double dx:List.of(-.76,0.1,1.4)){
   var first=new Vec3d(0,64,0);var second=new Vec3d(dx,64,.25);var expected=HandHoldPose.target(first,yaw,as,second,yaw+8,bs);var actual=ClientPeerArmLink.target(first,yaw,as,second,yaw+8,bs,link);
   assertEquals(expected.x,actual.x,1e-6);assertEquals(expected.y,actual.y,1e-6);assertEquals(expected.z,actual.z,1e-6);
   var old=HandHoldPose.apply(Map.of(),first,yaw,as,false,expected,.7f);var now=ClientPeerArmLink.apply(Map.of(),first,yaw,as,a,actual,.7f);
   for(String key:List.of("right_arm","right_forearm")){assertEquals(old.get(key).rx,now.get(key).rx,1e-5);assertEquals(old.get(key).ry,now.get(key).ry,1e-5);assertEquals(old.get(key).rz,now.get(key).rz,1e-5);}
   var oldSecond=HandHoldPose.apply(Map.of(),second,yaw+8,bs,true,expected,.7f);var nowSecond=ClientPeerArmLink.apply(Map.of(),second,yaw+8,bs,b,actual,.7f);
   for(String key:List.of("left_arm","left_forearm")){assertEquals(oldSecond.get(key).rx,nowSecond.get(key).rx,1e-5);assertEquals(oldSecond.get(key).ry,nowSecond.get(key).ry,1e-5);assertEquals(oldSecond.get(key).rz,nowSecond.get(key).rz,1e-5);}
  }
 }
}

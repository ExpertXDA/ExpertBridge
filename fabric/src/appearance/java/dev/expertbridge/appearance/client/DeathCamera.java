package dev.expertbridge.appearance.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** Presentation only: never changes player health, game mode, server camera entity or respawn packets. */
public final class DeathCamera {
 private static boolean enabled,started;
 private static Scene scene;
 private static Object level;
 private static float yaw;
 private static float pitch(Scene s){return (float)(1+8*Geometry.smooth(2,3.5,s.packet.clearance()));}
 public record View(Vec3 target,float yaw,float pitch,float distance){}
 private DeathCamera(){}
 static void enabled(boolean value){enabled=value;if(!value)clear("disabled");}
 static void offer(Scene value){
  var mc=Minecraft.getInstance();
  if(!enabled||!value.packet.death()||mc.player==null||mc.level==null||!mc.player.getUUID().equals(value.packet.subject())||value.origin==null)return;
  clear("replaced");scene=value;level=mc.level;started=false;yaw=chooseYaw(value,mc);
 }
 private static float chooseYaw(Scene s,Minecraft mc){
  Vec3 target=target(s);float first=s.packet.yaw()+180f,best=first;double score=-1;
  for(int j=0;j<8;j++){
   float candidate=first+j*45f;Vec3 desired=target.subtract(Vec3.directionFromRotation(pitch(s),candidate).scale(5.2));
   var hit=mc.level.clip(new ClipContext(target,desired,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,mc.player));
   double room=hit.getType()==HitResult.Type.MISS?5.2:hit.getLocation().distanceTo(target);
   double preference=room-.035*Math.min(j,8-j);if(preference>score){score=preference;best=candidate;}
  }return best;
 }
 static void stop(UUID instance){if(scene!=null&&scene.packet.instance().equals(instance))clear("scene stopped");}
 static void tick(){active();}
 static void disconnect(){clear("disconnect");enabled=false;}
 public static void skip(){clear("skip");}
 private static void clear(String why){if(started&&Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_DEATH_CAMERA_END "+why);scene=null;level=null;started=false;}
 private static Vec3 target(Scene s){double height=s.effect.id().equals("death.lunar_ascension")?1.8:1.04;return s.origin.add(0,Math.min(height,Math.max(.4,s.packet.clearance()*.58)),0);}
 public static boolean active(){
  if(!enabled||scene==null||!AppearanceClient.active()||dev.expertbridge.client.ClientCameras.hasActiveSession())return false;
  var mc=Minecraft.getInstance();
  if(mc.level!=level||mc.player==null||mc.getCameraEntity()!=mc.player||scene.age()>=scene.duration()||mc.player.position().distanceToSqr(scene.origin)>96){clear("expired/relocated");return false;}
  boolean dead=mc.player.isDeadOrDying()||mc.screen instanceof DeathScreen;
  if(!dead){if(started||scene.age()>.9)clear("respawned/not dead");return false;}
  // Allow the anchor to arrive after the sidecar; don't trap the player in a blank presentation.
  if(!scene.anchorSeen){if(scene.age()>1.1)clear("missing anchor");return false;}
  if(!started){started=true;if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_DEATH_CAMERA_START "+scene.packet.instance());}
  return true;
 }
 public static View view(){if(!active())return null;double t=scene.age();float d=(float)(4.25+.9*Geometry.smooth(0,.5,t));return new View(target(scene),yaw,pitch(scene),d);}
}
package dev.expertbridge.appearance.client;
import dev.expertbridge.client.ClientSceneExtensions;
import net.minecraft.client.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.UUID;
import static dev.expertbridge.appearance.client.Geometry.smooth;
public final class ArrivalCamera {
 private static Scene scene;private static Object level;private static boolean enabled,ready,started;
 private static float yaw;private static CameraType original;private static int stableTicks;private static Vec3 lastReadyPosition;
 static void enabled(boolean b){enabled=b;if(!b&&started){started=false;}}
 static void readyTick(){
  var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null){ready=false;stableTicks=0;lastReadyPosition=null;return;}
  if(ready)return;
  // Do not announce readiness while the receiving-terrain/authentication screen is still visible.
  if(mc.screen!=null||mc.player.isDeadOrDying()||!ClientSceneExtensions.connected()||mc.getConnection()==null||!net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(AppearanceClient.ArrivalPayload.TYPE)){stableTicks=0;lastReadyPosition=null;return;}
  Vec3 at=mc.player.position();
  stableTicks=lastReadyPosition!=null&&at.distanceToSqr(lastReadyPosition)<.001?stableTicks+1:0;lastReadyPosition=at;
  if(stableTicks>=5){ready=true;AppearanceClient.arrivalSignal(true);}
 }
 static void offer(Scene s){
  var mc=Minecraft.getInstance();if(!s.effect.category().equals("join")||s.origin==null||mc.player==null||!mc.player.getUUID().equals(s.packet.subject()))return;
  scene=s;level=mc.level;started=false;original=mc.options.getCameraType();yaw=s.packet.yaw()+180+(s.effect.id().equals("join.sands_of_time")?7:22);
  if(enabled&&mc.getCameraEntity()==mc.player&&!mc.player.isSpectator()){var target=target(s);double best=0;float bestYaw=yaw;for(int j=0;j<8;j++){float y=yaw+j*45;Vec3 desired=target.subtract(Vec3.directionFromRotation((float)(1+9*smooth(2,3.5,s.packet.clearance())),y).scale(4.5));var hit=mc.level.clip(new ClipContext(target,desired,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,mc.player));double d=hit.getType()==HitResult.Type.MISS?4.5:hit.getLocation().distanceTo(target);if(d>best){best=d;bestYaw=y;}}yaw=bestYaw;started=best>1.8;if(started&&Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_ARRIVAL_CAMERA_START "+s.packet.instance());}
 }
 private static Vec3 target(Scene s){double h=s.effect.id().equals("join.falling_star")?1.55:s.effect.id().equals("join.sands_of_time")?.9:1.12;return s.origin.add(0,Math.min(h,Math.max(.5,s.packet.clearance()*.58)),0);}
 static void stop(UUID id){if(scene!=null&&scene.packet.instance().equals(id))clear(false);}
 static void disconnect(){clear(false);ready=false;enabled=false;stableTicks=0;lastReadyPosition=null;}
 private static void clear(boolean notify){if(started&&Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_ARRIVAL_CAMERA_END");if(notify&&scene!=null)AppearanceClient.arrivalSignal(false);if(scene!=null&&notify)scene.finished=true;scene=null;started=false;level=null;}
 static void tick(){var mc=Minecraft.getInstance();if(scene==null)return;if(mc.player==null||mc.level!=level||scene.age()>=scene.duration()){clear(false);return;}
  if(mc.player.isDeadOrDying()||mc.player.hurtTime>0||mc.player.position().distanceToSqr(scene.origin)>.025||mc.options.keyUp.isDown()||mc.options.keyDown.isDown()||mc.options.keyLeft.isDown()||mc.options.keyRight.isDown()||mc.options.keyJump.isDown()||mc.options.keyAttack.isDown()||mc.options.keyUse.isDown()||(started&&(mc.getCameraEntity()!=mc.player||mc.player.isSpectator()||mc.options.getCameraType()!=original||mc.screen!=null))){clear(true);return;}// Delayed anchors are not a skip request. Leave the world scene and its other viewers intact.
  if(scene.age()>1.1&&!scene.anchorSeen){
   if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_LATE_ANCHOR "+scene.packet.instance());
   clear(false);
  }}
 public static boolean active(){return started&&scene!=null&&enabled&&AppearanceClient.active()&&!dev.expertbridge.client.ClientCameras.hasActiveSession()&&scene.anchorSeen&&scene.age()>=0&&scene.age()<scene.duration();}
 public static void skip(){clear(true);} public static void unsafeView(){started=false;}
 public static DeathCamera.View view(){if(!active())return null;double t=scene.age(),u=t/scene.duration();float dist=switch(scene.effect.id()){case "join.falling_star"->(float)(5.5-1.0*smooth(1.7,5.0,t));case "join.blossom"->(float)(3.6+1.6*smooth(.8,5.7,t));case "join.sands_of_time"->(float)(4.6-.6*smooth(1.4,5.8,t));default->(float)(4.1+.8*smooth(2.4,6.6,t));};float pitch=scene.effect.id().equals("join.sands_of_time")?(float)(16-9*smooth(1.4,5.8,t)):10;
  pitch=(float)(1+(pitch-1)*smooth(2,3.5,scene.packet.clearance()));
  return new DeathCamera.View(target(scene),yaw+(float)(8*Math.sin(Math.PI*u)),pitch,dist);}
}

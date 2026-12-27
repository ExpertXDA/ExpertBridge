package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.Familiars;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

final class FamiliarSound {
 private static long next;
 private SoundInstance playing;
 private String last="",played="";
 private long lastTime;
 void stop(){
  if(playing!=null)Minecraft.getInstance().getSoundManager().stop(playing);
  playing=null;
 }
 void update(Familiars.Definition def,String action,double age,Vec3 at,boolean enabled){
  var mc=Minecraft.getInstance();
  if(!enabled)stop();
  if(last.equals(action))return;
  last=action;
  if(!enabled||action.equals("idle")||action.equals("sneak")||action.equals("swim")||age>.48)return;
  boolean preview=at==null;
  boolean scene=action.equals("awakening");
  if(!preview&&(mc.player==null||at.distanceToSqr(mc.gameRenderer.getMainCamera().position())>100))return;
  long now=System.nanoTime();
  if(!preview&&!scene&&now<next||action.equals(played)&&now-lastTime<900_000_000L)return;
  lastTime=now;played=action;
  int i=switch(def.motion()){
   case SWIM->switch(action){case "pet","curious","eat","wave"->0;case "stretch","sleep","recall","nap","death"->1;case "play","summon","wake","respawn"->2;default->3;};
   case WING->switch(action){case "trick","hurt","sleep","nap"->0;case "roar","attack"->1;case "sneeze"->3;case "breath"->4;default->2;};
   case GROUND->switch(action){case "pet","feed","hold","yawn"->0;case "shake","sleep","nap","scratch"->1;case "sprint","jump","chase","hunt"->3;default->2;};
   case DRIFT->switch(action){case "awakening"->3;case "summon","pet","nap","sleep"->0;case "play","split","feed","recall","death"->1;default->2;};
   case PERCH->switch(action){case "rewind"->4;case "wind","summon","respawn"->3;case "repair","clock","sprint"->2;case "pet","sleep","nap","hurt"->1;default->0;};
  };
  var event=SoundEvent.createVariableRangeEvent(Identifier.parse("bridge_appearance:"+def.id()+"."+i));
  if(!preview)next=now+180_000_000L;
  stop();
  playing=preview?SimpleSoundInstance.forUI(event,1,.41f):new SimpleSoundInstance(event,SoundSource.PLAYERS,scene?.63f:.45f,1,RandomSource.create(),at.x,at.y,at.z);
  var result=mc.getSoundManager().play(playing);
  if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("FAMILIAR_AUDIO "+def.id()+"."+i+" "+action+" "+result);
 }
}

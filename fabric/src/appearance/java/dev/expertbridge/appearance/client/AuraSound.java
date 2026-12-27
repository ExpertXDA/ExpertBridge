package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.Auras;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

final class AuraSound {
 private static long next;
 private SoundInstance playing;
 private int previous=-1;
 void stop(){
  if(playing!=null)Minecraft.getInstance().getSoundManager().stop(playing);
  playing=null;
 }
 void update(Auras.Def d,double age,double scene,double exit,Vec3 at,boolean enabled){
  var mc=Minecraft.getInstance();
  double peak=switch(d.geometry()){case "dial"->3;case "curtain"->6;case "garden"->4;default->3.6;};
  int cue=exit>0?2:scene>=peak&&scene<peak+.4?1:age<.42?0:-1;
  if(!enabled)stop();
  if(previous==cue)return;
  previous=cue;
  if(!enabled||cue<0||exit>.25)return;
  if(at!=null&&(System.nanoTime()<next||mc.gameRenderer.getMainCamera().position().distanceToSqr(at)>64))return;
  if(at!=null)next=System.nanoTime()+280_000_000L;
  var id=d.id()+"."+cue;
  var ev=SoundEvent.createVariableRangeEvent(Identifier.parse("bridge_appearance:"+id));
  stop();
  playing=at==null?SimpleSoundInstance.forUI(ev,1,.26f):new SimpleSoundInstance(ev,SoundSource.PLAYERS,.28f,1,RandomSource.create(),at.x,at.y,at.z);
  var status=mc.getSoundManager().play(playing);
  if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("AURA_AUDIO "+id+" "+status);
 }
}

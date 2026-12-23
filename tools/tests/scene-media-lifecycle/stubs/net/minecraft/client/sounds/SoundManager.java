package net.minecraft.client.sounds;
import java.util.*;import net.minecraft.client.resources.sounds.*;import dev.expertbridge.client.ClientSceneMedia;
public class SoundManager{
 public int capacity=8, attempts;public boolean muted,delayOpen,staleAfterClose;
 public final List<SoundInstance> played=new ArrayList<>();public final Map<SoundInstance,AudioStream> channels=new IdentityHashMap<>();public final Set<SoundInstance> active=Collections.newSetFromMap(new IdentityHashMap<>());
 public void play(SoundInstance s){attempts++;played.add(s);if(muted||channels.size()>=capacity)return;active.add(s);channels.put(s,null);if(!delayOpen)open(s);}
 public void open(SoundInstance s){channels.put(s,ClientSceneMedia.openStream(s.getSound().getPath(),false).join());}
 public boolean isActive(SoundInstance s){return active.contains(s);}
 public void stop(SoundInstance s){active.remove(s);close(channels.remove(s));}
 public void finish(SoundInstance s){close(channels.remove(s));if(!staleAfterClose)active.remove(s);}
 public void finishAll(){for(var s:new ArrayList<>(channels.keySet()))finish(s);}
 private void close(AudioStream s){if(s!=null)try{s.close();}catch(Exception e){throw new RuntimeException(e);}}
 public void reset(){for(var s:new ArrayList<>(channels.keySet()))stop(s);active.clear();played.clear();attempts=0;capacity=8;muted=false;delayOpen=false;staleAfterClose=false;}
}

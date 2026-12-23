from pathlib import Path
root=Path(__file__).parent/'stubs'
sources={
'net/minecraft/resources/Identifier.java':'''package net.minecraft.resources; public record Identifier(String namespace,String path){public static Identifier fromNamespaceAndPath(String n,String p){return new Identifier(n,p);} public String getNamespace(){return namespace;} public String getPath(){return path;}}''',
'net/minecraft/sounds/SoundSource.java':'''package net.minecraft.sounds; public enum SoundSource{RECORDS}''',
'net/minecraft/util/valueproviders/ConstantFloat.java':'''package net.minecraft.util.valueproviders; public record ConstantFloat(float value){public static ConstantFloat of(float v){return new ConstantFloat(v);}}''',
'net/minecraft/client/resources/sounds/SoundInstance.java':'''package net.minecraft.client.resources.sounds; public interface SoundInstance{enum Attenuation{NONE} static Object createUnseededRandom(){return new Object();} Sound getSound();}''',
'net/minecraft/client/resources/sounds/AbstractSoundInstance.java':'''package net.minecraft.client.resources.sounds; import net.minecraft.resources.Identifier; import net.minecraft.sounds.SoundSource; import net.minecraft.client.sounds.*; public abstract class AbstractSoundInstance implements SoundInstance{protected Identifier identifier; protected float volume; protected boolean relative; protected Attenuation attenuation; protected Sound sound; public AbstractSoundInstance(Identifier i,SoundSource s,Object r){identifier=i;} public Sound getSound(){return sound;} public abstract WeighedSoundEvents resolve(SoundManager m);}''',
'net/minecraft/client/resources/sounds/Sound.java':'''package net.minecraft.client.resources.sounds; import net.minecraft.resources.Identifier; import net.minecraft.util.valueproviders.ConstantFloat; public record Sound(Identifier id){public enum Type{FILE}public Sound(Identifier i,ConstantFloat a,ConstantFloat b,int c,Type t,boolean e,boolean f,int g){this(i);}public Identifier getPath(){return id;}}''',
'net/minecraft/client/sounds/WeighedSoundEvents.java':'''package net.minecraft.client.sounds; import net.minecraft.resources.Identifier; import net.minecraft.client.resources.sounds.Sound; public class WeighedSoundEvents{public WeighedSoundEvents(Identifier i,Object x){}public void addSound(Sound s){}}''',
'net/minecraft/client/sounds/AudioStream.java':'''package net.minecraft.client.sounds; import java.io.IOException; import java.nio.ByteBuffer; public interface AudioStream extends AutoCloseable{javax.sound.sampled.AudioFormat getFormat();ByteBuffer read(int size)throws IOException;void close()throws IOException;}''',
'net/minecraft/client/sounds/SoundManager.java':'''package net.minecraft.client.sounds;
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
}''',
'net/minecraft/client/Minecraft.java':'''package net.minecraft.client;
import net.minecraft.client.sounds.SoundManager;import java.util.*;import net.minecraft.network.chat.Component;
public class Minecraft{private static final Minecraft INSTANCE=new Minecraft();public Object level=new Object(),player=new Object(),screen;public boolean paused;public final Options options=new Options();public final Font font=new Font();private final SoundManager sounds=new SoundManager();public static Minecraft getInstance(){return INSTANCE;}public SoundManager getSoundManager(){return sounds;}public boolean isPaused(){return paused;}public static class Options{public boolean hideGui;}public static class Font{public List<String> split(Component c,int w){return List.of(c.value());}public int width(String s){return s.length();}}}''',
'net/minecraft/network/chat/Component.java':'''package net.minecraft.network.chat;public record Component(String value){public static Component literal(String s){return new Component(s);}}''',
'net/minecraft/client/gui/GuiGraphics.java':'''package net.minecraft.client.gui;import net.minecraft.client.Minecraft;public class GuiGraphics{public int guiWidth(){return 640;}public int guiHeight(){return 480;}public void fill(int a,int b,int c,int d,int e){}public void drawString(Minecraft.Font f,String s,int a,int b,int c,boolean d){}}''',
'dev/expertbridge/client/ClientBridge.java':'''package dev.expertbridge.client;import java.util.*;import dev.expertbridge.core.Wire;public class ClientBridge{public static boolean enabled=true;public static long now=1000;public static final List<Wire.Packet> sent=new ArrayList<>();public static final List<String> errors=new ArrayList<>();public static boolean active(){return enabled;}public static long now(){return now;}public static long epoch(){return 1;}public static void send(Wire.Packet p){sent.add(p);}public static void recordError(String s){errors.add(s);}}''',
'dev/expertbridge/client/ClientAnimations.java':'''package dev.expertbridge.client;import java.util.UUID;import dev.expertbridge.api.ActorControl;public class ClientAnimations{public record MediaSample(double ticks,boolean paused,double distanceSquared){}public static MediaSample sample=new MediaSample(0,false,0);public static MediaSample mediaSample(UUID actor,ActorControl.Reference ref){return sample;}}''',
'dev/expertbridge/client/ClientPcmBank.java':'''package dev.expertbridge.client;import dev.expertbridge.api.SceneMedia;import dev.expertbridge.core.PcmAudio;public class ClientPcmBank{public static PcmAudio pcm;public static boolean available=true;public static boolean ready(SceneMedia.Resource r){return available;}public static PcmAudio get(SceneMedia.Resource r,String s){return available?pcm:null;}}''',
}
for path,data in sources.items():
 p=root/path;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(data+'\n')
print(f'Wrote {len(sources)} compile-only/native-free stubs')

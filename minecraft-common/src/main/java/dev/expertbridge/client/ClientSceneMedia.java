package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.*;
import java.io.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
/** Source-clock media only. No second animation clock; PCM data is immutable and bounded. */
public final class ClientSceneMedia {
 private static final class Live{SceneMediaWire.Set packet;String timeline;SceneMediaCueIndex index;long expires;boolean ack,audioComplete;Live(SceneMediaWire.Set p,String hash,SceneMediaCueIndex i){packet=p;timeline=hash;index=i;expires=ClientBridge.now()+p.lease();audioComplete=i.audioPaths().isEmpty();}}
 private record Caption(SceneMedia.Cue cue){}
 private static final Map<UUID,Live> live=new LinkedHashMap<>();
 private static final SceneMediaVoiceTracker<PcmSound> voices=new SceneMediaVoiceTracker<>(s->!s.retired&&Minecraft.getInstance().getSoundManager().isActive(s),ClientSceneMedia::stop);
 private static final Map<Identifier,PcmSound> streams=new ConcurrentHashMap<>();
 private static final List<Caption> captions=new ArrayList<>();
 private static final SceneMediaTimelineCache timelines=new SceneMediaTimelineCache();
 private static final SceneMediaWorkBudget work=new SceneMediaWorkBudget();
 private static long sequence;
 private ClientSceneMedia(){}
 public static void reset(){voices.reset();streams.clear();captions.clear();live.clear();timelines.clear();work.clear();sequence=0;}
 public static void receive(byte[] bytes){if(!ClientBridge.active())return;try{var m=SceneMediaWire.decode(bytes);
  if(m instanceof SceneMediaWire.Chunk c&&c.epoch()==ClientBridge.epoch()){Boolean result=timelines.accept(c,ClientBridge.now());if(result!=null)prepared(c.hash(),result);}
  else if(m instanceof SceneMediaWire.Forget f&&f.epoch()==ClientBridge.epoch()){timelines.forget(f.hash());for(var i=live.entrySet().iterator();i.hasNext();){var e=i.next();if(f.hash().equals(e.getValue().timeline)){stopToken(e.getKey());work.remove(e.getKey());i.remove();}}}
  else if(m instanceof SceneMediaWire.Use u&&u.epoch()==ClientBridge.epoch()){if(u.sequence()<=sequence)return;var cues=timelines.get(u.hash());var index=timelines.index(u.hash());if(cues!=null&&index!=null)accept(u.resolve(cues),u.hash(),index);else{sequence=u.sequence();removeLive(u.token());stopToken(u.token());prepared(u.hash(),false);}}
  else if(m instanceof SceneMediaWire.Set s&&s.epoch()==ClientBridge.epoch())accept(s,null,null);
  else if(m instanceof SceneMediaWire.Stop s&&s.epoch()==ClientBridge.epoch()){if(s.sequence()<=sequence)return;sequence=s.sequence();removeLive(s.token());stopToken(s.token());}
 }catch(IllegalArgumentException invalid){}}
 private static void prepared(String hash,boolean success){ClientBridge.send(new Wire.SceneMediaData(SceneMediaWire.encode(new SceneMediaWire.Prepared(ClientBridge.epoch(),hash,success))));}
 private static void accept(SceneMediaWire.Set s,String hash,SceneMediaCueIndex index){if(s.sequence()<=sequence)return;if(index==null)index=SceneMediaCueIndex.create(s.program().cues());if(index.size()!=s.program().cues().size())throw new IllegalArgumentException("Media cue index mismatch");sequence=s.sequence();Live old=live.get(s.token());if(old==null&&live.size()>=16)return;if(old!=null&&(!old.packet.owner().equals(s.owner())||!old.packet.program().scene().equals(s.program().scene())||!old.packet.program().actor().equals(s.program().actor())))return;if(!work.replace(s.token(),index))return;if(old!=null&&(!old.packet.program().reference().equals(s.program().reference())||!Objects.equals(old.packet.program().resource(),s.program().resource())||!old.packet.program().cues().equals(s.program().cues())))stopToken(s.token());live.put(s.token(),new Live(s,hash,index));}
 private static Live removeLive(UUID token){Live removed=live.remove(token);if(removed!=null)work.remove(token);return removed;}
 private static void stopToken(UUID token){voices.stopToken(token);}
 private static void stop(PcmSound s){s.retire();Minecraft.getInstance().getSoundManager().stop(s);}
 public static void tick(){var mc=Minecraft.getInstance();if(!ClientBridge.active()||mc.level==null||mc.player==null){reset();return;}captions.clear();voices.beginTick();long now=ClientBridge.now();int limited=0;for(String hash:timelines.expire(now))prepared(hash,false);
  for(var i=live.entrySet().iterator();i.hasNext();){var e=i.next();if(now>=e.getValue().expires){stopToken(e.getKey());work.remove(e.getKey());i.remove();}}
  int remaining=SceneMediaWorkBudget.MAX_TICK_CUES;
  for(var iterator=live.entrySet().iterator();iterator.hasNext();){var e=iterator.next();Live l=e.getValue();var p=l.packet.program();var sample=ClientAnimations.mediaSample(p.actor(),p.reference());
   if(sample==null||!ClientPcmBank.ready(p.resource()))continue;
   if(!l.audioComplete){if(!ClientPcmBank.complete(p.resource(),l.index.audioPaths()))continue;l.audioComplete=true;}
   if(!l.ack){l.ack=true;ClientBridge.send(new Wire.SceneMediaData(SceneMediaWire.encode(new SceneMediaWire.Ready(l.packet.epoch(),l.packet.sequence(),e.getKey()))));}
   if(sample.distanceSquared()>1024)continue;double time=sample.ticks()+p.offsetTicks();
   int[] active=l.index.active(time);if(active.length>remaining){stopToken(e.getKey());work.remove(e.getKey());iterator.remove();ClientBridge.recordError("Scene media tick budget exceeded");continue;}remaining-=active.length;
   for(int cue:active){var c=p.cues().get(cue);
    if(c.kind()==SceneMedia.Kind.TEXT){if(captions.size()<4)captions.add(new Caption(c));}
    else if(p.audioEnabled()&&!sample.paused()&&!mc.isPaused()){
     var attempt=voices.cue(e.getKey(),p.pass(),cue,c.volume(),()->{
      var pcm=ClientPcmBank.get(p.resource(),c.value());PcmSound sound=new PcmSound(pcm,c.volume(),c.offset()+time-c.start());
      streams.put(sound.getSound().getPath(),sound);
      try{mc.getSoundManager().play(sound);return sound;}catch(RuntimeException failure){stop(sound);ClientBridge.recordError("Scene audio start failed: "+failure.getClass().getSimpleName());return null;}
     });
     if(attempt==SceneMediaVoiceTracker.Attempt.LIMIT_REACHED)limited++;
    }
   }
  }
  voices.endTick();
  if(limited>0)ClientBridge.recordError("Scene audio voice limit: "+limited+" cue(s) were not started");
 }
 /** Called only for our unpredictable registered stream IDs by the native sound-buffer hook. */
 public static CompletableFuture<AudioStream> openStream(Identifier id,boolean looping){
  PcmSound s=streams.get(id);
  // Never let a late callback for one of our retired IDs fall through to resource loading.
  if(s==null)return id.getNamespace().equals("expertbridge_pcm")?CompletableFuture.failedFuture(new IOException("PCM cue no longer active")):null;
  if(looping){s.retire();return CompletableFuture.failedFuture(new IOException("PCM cue cannot loop"));}
  return s.open();
 }
 public static void render(GuiGraphics g){var mc=Minecraft.getInstance();if(mc.options.hideGui||mc.screen!=null||mc.player==null||mc.level==null)return;int row=0;for(var caption:captions){var c=caption.cue();var lines=mc.font.split(Component.literal(c.value()),Math.max(1,Math.min(360,g.guiWidth()-30)));int y=Math.min(g.guiHeight()-85-lines.size()*10,g.guiHeight()*c.screenY()/100+row);for(var line:lines){int w=mc.font.width(line);g.fill((g.guiWidth()-w)/2-4,y-2,(g.guiWidth()+w)/2+4,y+10,-1340073685);g.drawString(mc.font,line,(g.guiWidth()-w)/2,y,0xff000000|c.color(),true);y+=10;}row+=lines.size()*10+3;}}
 private static final class PcmSound extends AbstractSoundInstance{
  final PcmAudio pcm;final double offset;volatile boolean retired;private PcmStream opened;
  PcmSound(PcmAudio pcm,float gain,double offset){super(Identifier.fromNamespaceAndPath("expertbridge_pcm",UUID.randomUUID().toString()),SoundSource.RECORDS,SoundInstance.createUnseededRandom());this.pcm=pcm;this.offset=Math.max(0,offset);volume=gain;relative=true;attenuation=SoundInstance.Attenuation.NONE;sound=new Sound(identifier,ConstantFloat.of(1),ConstantFloat.of(1),1,Sound.Type.FILE,true,false,16);}
  synchronized CompletableFuture<AudioStream> open(){
   if(retired||opened!=null)return CompletableFuture.failedFuture(new IOException("PCM cue already opened or retired"));
   opened=new PcmStream(pcm,offset,this::completed);return CompletableFuture.completedFuture(opened);
  }
  private synchronized void completed(){retired=true;streams.remove(getSound().getPath(),this);}
  synchronized void retire(){completed();if(opened!=null)opened.close();}
  @Override public WeighedSoundEvents resolve(SoundManager manager){var result=new WeighedSoundEvents(identifier,null);result.addSound(sound);return result;}
 }
 public static final class PcmStream implements AudioStream{
  private final PcmAudio pcm;private final Runnable onClose;private int position;private boolean closed;
  public PcmStream(PcmAudio pcm,double offset){this(pcm,offset,()->{});}
  PcmStream(PcmAudio pcm,double offset,Runnable onClose){this.pcm=Objects.requireNonNull(pcm);this.onClose=Objects.requireNonNull(onClose);position=pcm.offsetBytes(offset);}
  public javax.sound.sampled.AudioFormat getFormat(){return new javax.sound.sampled.AudioFormat(pcm.rate(),16,pcm.channels(),true,false);}
  public synchronized ByteBuffer read(int size)throws IOException{if(closed)throw new IOException("PCM stream closed");int frame=pcm.frameBytes(),requested=Math.max(frame,Math.min(262144,size)/frame*frame);ByteBuffer out=ByteBuffer.allocateDirect(requested);position+=pcm.copy(position,out);return out.flip();}
  public void close(){
   synchronized(this){if(closed)return;closed=true;}
   // EOF is NOT completion: native OpenAL buffers can still contain audible data.
   // Only native stream close (or explicit retirement) releases our voice.
   onClose.run();
  }
 }
}

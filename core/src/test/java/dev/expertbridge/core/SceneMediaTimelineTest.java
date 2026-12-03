package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SceneMediaTimelineTest {
 private final UUID viewer=UUID.randomUUID(),actor=UUID.randomUUID();
 private final ActionId owner=new ActionId("example:media");
 private final AtomicLong now=new AtomicLong();
 private final List<SceneMediaWire.Message> sent=new ArrayList<>();
 private final SceneMediaTimelineCache cache=new SceneMediaTimelineCache();
 private final ServerSceneMedia server=new ServerSceneMedia(v->true,(v,b)->sent.add(SceneMediaWire.decode(((Wire.SceneMediaData)Wire.decode(b)).payload())),now::get,e->{throw e;},(v,o,a,r)->true,(Visuals)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{Visuals.class},(o,m,a)->true));
 private List<SceneMedia.Cue> cues(int n,String text){return Collections.nCopies(n,new SceneMedia.Cue(SceneMedia.Kind.TEXT,0,60,text,Integer.MIN_VALUE,1,0xffffff,Integer.MAX_VALUE));}
 private SceneMedia.Program program(List<SceneMedia.Cue> cues){return new SceneMedia.Program(UUID.randomUUID(),actor,new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()),null,cues,0,0,true);}
 private int processed;
 private void transfer(){server.tick();var messages=List.copyOf(sent.subList(processed,sent.size()));processed=sent.size();assertTrue(messages.stream().filter(m->m instanceof SceneMediaWire.Chunk).count()<=2);for(var message:messages){assertTrue(SceneMediaWire.encode(message).length<=SceneMediaWire.MAX_PACKET);if(message instanceof SceneMediaWire.Chunk chunk){var result=cache.accept(chunk,now.get());if(result!=null)server.prepared(viewer,new SceneMediaWire.Prepared(1,chunk.hash(),result));}else if(message instanceof SceneMediaWire.Forget forget)cache.forget(forget.hash());}now.addAndGet(50);}
 @Test void allSourceBoundsFitOneBoundedResourceWithoutTruncation(){
  var many=cues(100000,"");var encoded=SceneMediaTimeline.encode(many);assertEquals(many,SceneMediaTimeline.decode(encoded));assertTrue(encoded.length<SceneMediaTimeline.MAX_BYTES);
  var text=cues(128,"語".repeat(4096));assertEquals(text,SceneMediaTimeline.decode(SceneMediaTimeline.encode(text)));
  assertThrows(IllegalArgumentException.class,()->SceneMedia.validate(cues(100001,"")));
  assertThrows(IllegalArgumentException.class,()->SceneMedia.validate(cues(129,"x".repeat(4096))));
  assertThrows(IllegalArgumentException.class,()->SceneMediaTimeline.decode(Arrays.copyOf(encoded,encoded.length+1)));
 }
 @Test void slowPreparationRequiresExactEpochAndCompleteAckThenUsesTinyRenewals(){
  server.negotiate(viewer,1,SceneMedia.VERSION);var cues=cues(128,"語".repeat(4096));var program=program(cues);var bytes=SceneMediaTimeline.encode(cues);var hash=SceneMediaTimeline.hash(bytes);
  assertFalse(server.prepare(viewer,cues));server.prepared(viewer,new SceneMediaWire.Prepared(1,hash,true));assertFalse(server.prepare(viewer,cues));assertThrows(IllegalStateException.class,()->server.start(viewer,owner,program,20000,()->true));
  for(int i=0;i<100&&!server.prepare(viewer,cues);i++)transfer();assertTrue(server.prepare(viewer,cues));assertEquals(cues,cache.get(hash));
  UUID token=server.start(viewer,owner,program,20000,()->true);var bind=(SceneMediaWire.Use)sent.getLast();assertTrue(SceneMediaWire.encode(bind).length<400);assertEquals(bind,SceneMediaWire.decode(SceneMediaWire.encode(bind)));assertEquals(program,bind.resolve(cache.get(hash)).program());
  assertFalse(server.ready(viewer,token));server.acknowledge(viewer,new SceneMediaWire.Ready(2,bind.sequence(),token));assertFalse(server.ready(viewer,token));server.acknowledge(viewer,new SceneMediaWire.Ready(1,bind.sequence(),token));assertTrue(server.ready(viewer,token));
  sent.clear();assertTrue(server.update(viewer,token,program,20000));assertEquals(1,sent.size());assertInstanceOf(SceneMediaWire.Use.class,sent.getFirst());
  server.negotiate(viewer,2,SceneMedia.VERSION);assertFalse(server.prepare(viewer,cues));assertFalse(server.ready(viewer,token));server.prepared(viewer,new SceneMediaWire.Prepared(1,hash,true));assertFalse(server.prepare(viewer,cues));
 }
 @Test void corruptReorderedExpiredAndOversizedDefinitionsNeverPublish(){
  byte[] bytes=SceneMediaTimeline.encode(cues(1000,"caption"));String hash=SceneMediaTimeline.hash(bytes);byte[] first=Arrays.copyOfRange(bytes,0,16384);
  var chunk=new SceneMediaWire.Chunk(1,hash,bytes.length,0,first);first[0]=0;assertEquals(bytes[0],chunk.bytes()[0]);byte[] exposed=chunk.bytes();exposed[0]=0;assertEquals(bytes[0],chunk.bytes()[0]);
  assertNull(cache.accept(chunk,0));assertFalse(cache.accept(chunk,1));assertNull(cache.get(hash));assertNull(cache.accept(chunk,2));assertTrue(cache.expire(30002).contains(hash));assertNull(cache.get(hash));
  byte[] bad=bytes.clone();bad[0]=0;Boolean outcome=null;for(int i=0;i<(bad.length+16383)/16384;i++)outcome=cache.accept(new SceneMediaWire.Chunk(1,hash,bad.length,i,Arrays.copyOfRange(bad,i*16384,Math.min(bad.length,(i+1)*16384))),0);assertEquals(false,outcome);assertNull(cache.get(hash));
  assertThrows(IllegalArgumentException.class,()->new SceneMediaWire.Chunk(1,hash,SceneMediaTimeline.MAX_BYTES+1,0,new byte[16384]));
  assertThrows(IllegalArgumentException.class,()->new SceneMediaWire.Chunk(1,hash,bytes.length,Integer.MAX_VALUE,new byte[1]));
  assertThrows(IllegalArgumentException.class,()->SceneMediaWire.encode(new SceneMediaWire.Set(1,1,UUID.randomUUID(),owner,program(cues(65,"")),1000)));
 }
 @Test void excessiveConcurrentCuesNeverPublishToTheTickPath(){
  var crowded=cues(SceneMediaCueIndex.MAX_ACTIVE_CUES+1,"");byte[] bytes=SceneMediaTimeline.encode(crowded);String hash=SceneMediaTimeline.hash(bytes);Boolean outcome=null;
  for(int i=0;i<(bytes.length+SceneMediaTimeline.CHUNK_BYTES-1)/SceneMediaTimeline.CHUNK_BYTES;i++)outcome=cache.accept(new SceneMediaWire.Chunk(1,hash,bytes.length,i,Arrays.copyOfRange(bytes,i*SceneMediaTimeline.CHUNK_BYTES,Math.min(bytes.length,(i+1)*SceneMediaTimeline.CHUNK_BYTES))),0);
  assertEquals(false,outcome);assertNull(cache.get(hash));assertNull(cache.index(hash));
 }
 @Test void activeResourcesArePinnedAndOldUnboundDefinitionsCanBeEvicted(){
  server.negotiate(viewer,1,SceneMedia.VERSION);var first=cues(65,"first");server.prepare(viewer,first);transfer();assertTrue(server.prepare(viewer,first));UUID token=server.start(viewer,owner,program(first),30000,()->true);String pinned=SceneMediaTimeline.hash(SceneMediaTimeline.encode(first));
  for(int i=0;i<33;i++){var next=cues(65,"resource"+i);assertFalse(server.prepare(viewer,next));transfer();assertTrue(server.prepare(viewer,next));}
  assertFalse(sent.stream().anyMatch(m->m instanceof SceneMediaWire.Forget f&&f.hash().equals(pinned)));assertTrue(sent.stream().anyMatch(m->m instanceof SceneMediaWire.Forget));assertTrue(server.update(viewer,token,programWithScene(first,((SceneMediaWire.Use)sent.stream().filter(m->m instanceof SceneMediaWire.Use).findFirst().orElseThrow()).scene()),30000));
 }
 private SceneMedia.Program programWithScene(List<SceneMedia.Cue> cues,UUID scene){var p=program(cues);return new SceneMedia.Program(scene,p.actor(),p.reference(),null,cues,0,0,true);}
 @Test void timeoutHasBoundedRetriesAndDisconnectClearsPreparation(){
  server.negotiate(viewer,1,SceneMedia.VERSION);var cues=cues(65,"retry");for(int attempt=0;attempt<3;attempt++){assertFalse(server.prepare(viewer,cues));now.addAndGet(30000);server.tick();now.addAndGet(1000);}int old=sent.size();assertFalse(server.prepare(viewer,cues));server.tick();assertEquals(old,sent.size());server.disconnect(viewer);server.negotiate(viewer,2,SceneMedia.VERSION);assertFalse(server.prepare(viewer,cues));server.tick();assertTrue(sent.getLast() instanceof SceneMediaWire.Chunk);
 }
}

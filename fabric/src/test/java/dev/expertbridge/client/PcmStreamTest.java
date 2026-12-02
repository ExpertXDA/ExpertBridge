package dev.expertbridge.client;
import dev.expertbridge.core.PcmAudio;
import java.nio.*;import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PcmStreamTest{
 private static PcmAudio pcm(){int frames=100000;ByteBuffer b=ByteBuffer.allocate(14+frames*4);b.putInt(0x45425043).put((byte)1).putInt(44100).put((byte)2).putInt(frames);for(int i=0;i<frames*4;i++)b.put((byte)i);return PcmAudio.decode(b.array());}
 @Test void nativeStreamIsDirectAlignedBoundedAndLossless()throws Exception{PcmAudio data=pcm();try(var stream=new ClientSceneMedia.PcmStream(data,1)){assertEquals(44100,stream.getFormat().getFrameRate());assertEquals(4,stream.getFormat().getFrameSize());assertFalse(stream.getFormat().isBigEndian());ByteBuffer first=stream.read(13);assertTrue(first.isDirect());assertEquals(12,first.remaining());int start=8820;for(int i=0;i<12;i++)assertEquals((byte)(start+i),first.get());assertEquals(262144,stream.read(Integer.MAX_VALUE).remaining());assertEquals(4,stream.read(-100).remaining());}var closed=new ClientSceneMedia.PcmStream(data,0);closed.close();assertThrows(IOException.class,()->closed.read(4));}
 @Test void lateJoinAtOrBeyondEndIsEmpty()throws Exception{try(var stream=new ClientSceneMedia.PcmStream(pcm(),1000)){assertFalse(stream.read(65536).hasRemaining());}}
 @Test void decodedEofDoesNotRetireBufferedNativeAudioButCloseDoesExactlyOnce()throws Exception{
  var closed=new java.util.concurrent.atomic.AtomicInteger();
  var stream=new ClientSceneMedia.PcmStream(pcm(),1000,closed::incrementAndGet);
  assertFalse(stream.read(65536).hasRemaining());assertFalse(stream.read(65536).hasRemaining());assertEquals(0,closed.get());
  stream.close();stream.close();assertEquals(1,closed.get());assertThrows(IOException.class,()->stream.read(4));
 }
 @Test void concurrentRetirementAndNativeCloseNotifyOnlyOnce()throws Exception{
  var closed=new java.util.concurrent.atomic.AtomicInteger();
  var stream=new ClientSceneMedia.PcmStream(pcm(),0,closed::incrementAndGet);
  var a=new Thread(stream::close);var b=new Thread(stream::close);a.start();b.start();a.join();b.join();
  assertEquals(1,closed.get());assertThrows(IOException.class,()->stream.read(4));
 }
}

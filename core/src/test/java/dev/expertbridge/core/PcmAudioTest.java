package dev.expertbridge.core;
import java.nio.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PcmAudioTest{
 static byte[] encoded(int rate,int channels,int frames){ByteBuffer b=ByteBuffer.allocate(14+frames*channels*2);b.putInt(0x45425043).put((byte)1).putInt(rate).put((byte)channels).putInt(frames);for(int i=0;i<frames*channels*2;i++)b.put((byte)i);return b.array();}
 @Test void exactPcmBytesAlignedSkippingAndImmutableInput(){byte[] b=encoded(44100,2,4410);PcmAudio pcm=PcmAudio.decode(b);assertEquals(44100,pcm.rate());assertEquals(2,pcm.channels());assertEquals(4410,pcm.frames());assertEquals(0,pcm.offsetBytes(0));assertEquals(8820,pcm.offsetBytes(1));assertEquals(17640,pcm.offsetBytes(20));assertEquals(17640,pcm.offsetBytes(Double.MAX_VALUE));b[14]=99;var out=ByteBuffer.allocate(13);assertEquals(12,pcm.copy(0,out));assertEquals(0,out.array()[0]);assertEquals(11,out.array()[11]);assertThrows(IllegalArgumentException.class,()->pcm.copy(1,out));assertThrows(IllegalArgumentException.class,()->pcm.offsetBytes(Double.NaN));}
 @Test void rejectUnsafeFormatAndLength(){assertThrows(IllegalArgumentException.class,()->PcmAudio.decode(new byte[13]));assertThrows(IllegalArgumentException.class,()->PcmAudio.decode(encoded(7999,1,4)));assertThrows(IllegalArgumentException.class,()->PcmAudio.decode(encoded(96001,1,4)));assertThrows(IllegalArgumentException.class,()->PcmAudio.decode(encoded(44100,3,4)));byte[] b=encoded(44100,2,8);b[13]=9;assertThrows(IllegalArgumentException.class,()->PcmAudio.decode(b));byte[] c=encoded(44100,2,8);c[4]=2;assertThrows(IllegalArgumentException.class,()->PcmAudio.decode(c));}
}

package dev.expertbridge.core;
import java.nio.*;
import java.util.*;
/** Strict immutable signed16 little-endian PCM. Decoders run at build time, not from server code. */
public final class PcmAudio {
 public static final int MAX_BYTES=8*1024*1024,HEADER=14;
 private final byte[] data;private final int rate,channels,frames;
 private PcmAudio(int rate,int channels,int frames,byte[] data){this.rate=rate;this.channels=channels;this.frames=frames;this.data=data;}
 public static PcmAudio decode(byte[] encoded){Objects.requireNonNull(encoded);if(encoded.length<HEADER||encoded.length>MAX_BYTES)throw new IllegalArgumentException("PCM size");ByteBuffer b=ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN);if(b.getInt()!=0x45425043||b.get()!=1)throw new IllegalArgumentException("PCM format");int rate=b.getInt(),channels=Byte.toUnsignedInt(b.get()),frames=b.getInt();if(rate<8000||rate>96000||channels<1||channels>2||frames<1||frames>rate*120||(long)frames*channels*2!=b.remaining())throw new IllegalArgumentException("PCM bounds");byte[] pcm=new byte[b.remaining()];b.get(pcm);return new PcmAudio(rate,channels,frames,pcm);}
 public int rate(){return rate;}public int channels(){return channels;}public int frames(){return frames;}public int frameBytes(){return channels*2;}public int bytes(){return data.length;}
 public int offsetBytes(double ticks){if(!Double.isFinite(ticks)||ticks<0)throw new IllegalArgumentException("PCM offset");long frame=(long)(ticks/20.0*rate);return (int)(Math.min(frames,frame)*frameBytes());}
 public int copy(int offset,ByteBuffer target){if(offset<0||offset>data.length||offset%frameBytes()!=0)throw new IllegalArgumentException("PCM read offset");int n=Math.min(target.remaining()/frameBytes()*frameBytes(),data.length-offset);target.put(data,offset,n);return n;}
}

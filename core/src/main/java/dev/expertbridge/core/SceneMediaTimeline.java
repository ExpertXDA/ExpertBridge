package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.io.*;
import java.security.*;
import java.util.*;

/** Generic immutable cue resource. No source-specific parser, clock or executable payload. */
public final class SceneMediaTimeline {
 public static final int MAX_BYTES=5*1024*1024,CHUNK_BYTES=16384,MAX_SESSION_BYTES=32*1024*1024,MAX_RESOURCES=32;
 private SceneMediaTimeline(){}
 public static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}}
 public static void writeCue(DataOutputStream out,SceneMedia.Cue cue)throws IOException{out.writeByte(cue.kind().ordinal());out.writeInt(cue.start());out.writeInt(cue.duration());out.writeUTF(cue.value());out.writeInt(cue.offset());out.writeFloat(cue.volume());out.writeInt(cue.color());out.writeInt(cue.screenY());}
 public static SceneMedia.Cue readCue(DataInputStream in)throws IOException{int kind=in.readUnsignedByte();if(kind>=SceneMedia.Kind.values().length)throw new IllegalArgumentException("Media cue type");return new SceneMedia.Cue(SceneMedia.Kind.values()[kind],in.readInt(),in.readInt(),in.readUTF(),in.readInt(),in.readFloat(),in.readInt(),in.readInt());}
 public static byte[] encode(List<SceneMedia.Cue> cues){cues=SceneMedia.validate(cues);try{var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);out.writeInt(0x45424354);out.writeByte(1);out.writeInt(cues.size());for(var cue:cues)writeCue(out,cue);if(bytes.size()>MAX_BYTES)throw new IllegalArgumentException("Media definition budget");return bytes.toByteArray();}catch(IOException impossible){throw new AssertionError(impossible);}}
 public static List<SceneMedia.Cue> decode(byte[] bytes){if(bytes==null||bytes.length>MAX_BYTES)throw new IllegalArgumentException("Media definition budget");try{var in=new DataInputStream(new ByteArrayInputStream(bytes));if(in.readInt()!=0x45424354||in.readUnsignedByte()!=1)throw new IllegalArgumentException("Media definition header");int count=in.readInt();if(count<1||count>SceneMedia.MAX_CUES||count>(bytes.length-9)/27)throw new IllegalArgumentException("Media cue count");var cues=new ArrayList<SceneMedia.Cue>(count);long chars=0;for(int n=0;n<count;n++){var cue=readCue(in);if((chars+=cue.value().length())>SceneMedia.MAX_TEXT_CHARS)throw new IllegalArgumentException("Media text budget");cues.add(cue);}if(in.available()!=0)throw new IllegalArgumentException("Trailing media definition");return SceneMedia.validate(cues);}catch(IOException invalid){throw new IllegalArgumentException("Truncated media definition",invalid);}}
}

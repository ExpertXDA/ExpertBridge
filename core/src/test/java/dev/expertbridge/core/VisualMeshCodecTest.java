package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class VisualMeshCodecTest {
 static byte[] png(){
  try{var bytes=new ByteArrayOutputStream();bytes.write(new byte[]{(byte)137,80,78,71,13,10,26,10});var header=ByteBuffer.allocate(13).putInt(1).putInt(1).put((byte)8).put((byte)6).put((byte)0).put((byte)0).put((byte)0).array();chunk(bytes,"IHDR",header);var image=new ByteArrayOutputStream();try(var zip=new DeflaterOutputStream(image)){zip.write(new byte[]{0,(byte)255,(byte)128,(byte)200,(byte)255});}chunk(bytes,"IDAT",image.toByteArray());chunk(bytes,"IEND",new byte[0]);return bytes.toByteArray();}catch(IOException e){throw new UncheckedIOException(e);}
 }
 static void chunk(ByteArrayOutputStream bytes,String type,byte[] data)throws IOException{var out=new DataOutputStream(bytes);var name=type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);out.writeInt(data.length);out.write(name);out.write(data);var crc=new CRC32();crc.update(name);crc.update(data);out.writeInt((int)crc.getValue());}
 private VisualMesh.Asset asset(){return new VisualMesh.Asset(new ActionId("independent:triangle"),List.of(new VisualMesh.Part("surface",List.of(new VisualMesh.Vertex(0,1,0,.5f,0),new VisualMesh.Vertex(-1,-1,0,0,1),new VisualMesh.Vertex(1,-1,0,1,1)),List.of(new VisualMesh.Triangle(0,1,2)))),new VisualMesh.Png(1,1,png()));}
 @Test void immutableAssetHasDeterministicBoundedRoundTrip(){
  var value=asset();byte[] first=VisualMeshCodec.encode(value),second=VisualMeshCodec.encode(value);assertArrayEquals(first,second);assertEquals(value,VisualMeshCodec.decode(first));
  byte[] returned=value.texture().bytes();returned[0]=0;assertEquals((byte)137,value.texture().bytes()[0]);
 }
 @Test void malformedTextureAndGeometryNeverReachANativeRenderer(){
  var bytes=png();bytes[20]^=1;assertThrows(IllegalArgumentException.class,()->new VisualMesh.Png(1,1,bytes));assertThrows(IllegalArgumentException.class,()->new VisualMesh.Png(2,1,png()));
  assertThrows(IllegalArgumentException.class,()->new VisualMesh.Vertex(Float.NaN,0,0,0,0));assertThrows(IllegalArgumentException.class,()->new VisualMesh.Vertex(0,0,0,1.1f,0));
  var vertices=asset().parts().getFirst().vertices();assertThrows(IllegalArgumentException.class,()->new VisualMesh.Part("x",vertices,List.of(new VisualMesh.Triangle(0,1,3))));
  assertThrows(IllegalArgumentException.class,()->new VisualMesh.Part("x",List.of(vertices.getFirst(),vertices.getFirst(),vertices.getFirst()),List.of(new VisualMesh.Triangle(0,1,2))));
 }
 @Test void decoderRejectsTruncationTrailingBytesAndOversizedPayloadBeforeAllocation(){
  byte[] bytes=VisualMeshCodec.encode(asset());for(int i=0;i<bytes.length;i++){int end=i;assertThrows(IllegalArgumentException.class,()->VisualMeshCodec.decode(Arrays.copyOf(bytes,end)));}
  assertThrows(IllegalArgumentException.class,()->VisualMeshCodec.decode(Arrays.copyOf(bytes,bytes.length+1)));assertThrows(IllegalArgumentException.class,()->VisualMeshCodec.decode(new byte[VisualMesh.MAX_ENCODED_BYTES+1]));
 }
 @Test void tinyPngHeaderCannotHideAnOversizedInflatedStream(){
  try{var original=png();var bytes=new ByteArrayOutputStream();bytes.write(original,0,33);var compressed=new ByteArrayOutputStream();try(var zip=new DeflaterOutputStream(compressed)){zip.write(new byte[1024*1024]);}chunk(bytes,"IDAT",compressed.toByteArray());chunk(bytes,"IEND",new byte[0]);assertThrows(IllegalArgumentException.class,()->new VisualMesh.Png(1,1,bytes.toByteArray()));}
  catch(IOException error){throw new UncheckedIOException(error);}
 }
}

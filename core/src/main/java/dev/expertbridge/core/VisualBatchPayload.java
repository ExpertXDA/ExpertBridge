package dev.expertbridge.core;
import java.util.*;
/** Internal immutable wire payload. No caller code, array aliases, or platform objects reach worker. */
final class VisualBatchPayload {
 private final List<byte[]> frames; private final int encodedBytes;
 VisualBatchPayload(List<byte[]> input){
  Objects.requireNonNull(input); if(input.isEmpty()||input.size()>128)throw new IllegalArgumentException("Visual batch count");
  var copy=new ArrayList<byte[]>(input.size());int size=3;
  for(byte[] frame:input){Objects.requireNonNull(frame);if(frame.length==0||frame.length>Wire.MAX_BYTES-8)throw new IllegalArgumentException("Visual batch frame length");size=Math.addExact(size,2+frame.length);if(size>Wire.MAX_BYTES-64)throw new IllegalArgumentException("Protected visual batch length");copy.add(frame.clone());}
  frames=List.copyOf(copy);encodedBytes=size;
 }
 int encodedBytes(){return encodedBytes;}
 byte[] encode(){byte[] bytes=Wire.encode(new Wire.VisualBatch(frames));if(bytes.length!=encodedBytes)throw new IllegalStateException("Visual batch encoded-size mismatch");return bytes;}
}

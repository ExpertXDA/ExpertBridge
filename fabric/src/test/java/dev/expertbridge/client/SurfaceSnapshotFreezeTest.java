package dev.expertbridge.client;

import dev.expertbridge.avatar.contact.SurfaceSnapshot;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceSnapshotFreezeTest {
 private static void quad(SurfaceSnapshot surface, float z) {
  for (float[] xy : new float[][] {{0,0},{1,0},{1,1},{0,1}}) {
   surface.vertex(xy[0],xy[1],z);surface.texture(xy[0],xy[1]);surface.normal(0,0,1);surface.next();
  }
 }
 @Test void frozenCopyKeepsExactGeometryAfterSourceReuse() {
  var original=new SurfaceSnapshot(16);quad(original,0);var frozen=original.freeze();
  assertEquals(1,frozen.quads());assertEquals((4*8+6)*Float.BYTES,frozen.capacity());
  original.reset(SurfaceSnapshot.OPAQUE);quad(original,2);
  var hit=new SurfaceSnapshot.Hit();assertTrue(frozen.ray(new Vector3f(.5f,.5f,1),new Vector3f(0,0,-1),4,hit,false));
  assertEquals(1,hit.distance,1e-6);assertEquals(0,hit.point.z,1e-6);
  assertThrows(IllegalStateException.class,()->frozen.reset(SurfaceSnapshot.OPAQUE));
  assertThrows(IllegalStateException.class,()->frozen.vertex(0,0,0));
 }
 @Test void emptyIncompleteAndInvalidSnapshotsKeepTheirContracts() {
  var empty=new SurfaceSnapshot(4).freeze();assertEquals(0,empty.capacity());
  assertFalse(empty.ray(new Vector3f(0,0,1),new Vector3f(0,0,-1),2,new SurfaceSnapshot.Hit(),false));
  var partial=new SurfaceSnapshot(4);partial.vertex(0,0,0);partial.texture(0,0);partial.normal(0,0,1);partial.next();
  assertThrows(IllegalStateException.class,partial::freeze);
  assertThrows(IllegalArgumentException.class,()->new SurfaceSnapshot(5));
  var limit=new SurfaceSnapshot(4);quad(limit,0);assertThrows(IllegalArgumentException.class,()->limit.vertex(0,0,0));
 }
}

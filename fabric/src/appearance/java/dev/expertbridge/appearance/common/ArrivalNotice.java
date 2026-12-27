package dev.expertbridge.appearance.common;

import java.nio.ByteBuffer;
import java.util.UUID;

/** Optional S2C notice for the brief interval between player tracking and arrival readiness. */
public record ArrivalNotice(UUID player,int entityId,double x,double y,double z) {
 public static final String CHANNEL=dev.expertbridge.api.AppearancePack.NOTICE;
 public static final int SIZE=44;
 public ArrivalNotice {
  if(player==null||entityId<0||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))
   throw new IllegalArgumentException("Invalid arrival notice");
 }
 public byte[] encode(){
  return ByteBuffer.allocate(SIZE).putLong(player.getMostSignificantBits()).putLong(player.getLeastSignificantBits())
    .putInt(entityId).putDouble(x).putDouble(y).putDouble(z).array();
 }
 public static ArrivalNotice decode(byte[] bytes){
  if(bytes.length!=SIZE)throw new IllegalArgumentException("Arrival notice size");
  var b=ByteBuffer.wrap(bytes);
  return new ArrivalNotice(new UUID(b.getLong(),b.getLong()),b.getInt(),b.getDouble(),b.getDouble(),b.getDouble());
 }
 public boolean matches(UUID id,int entity,double px,double py,double pz,long elapsedMs){
  double dx=x-px,dy=y-py,dz=z-pz;
  return elapsedMs>=0&&elapsedMs<1750&&player.equals(id)&&entity==entityId&&dx*dx+dy*dy+dz*dz<.04;
 }
}

package dev.expertbridge.appearance.common;
/** Independent optional channel; scene protocol v1 and older clients remain unchanged. */
public final class DeathCameraPreference {
 public static final String CHANNEL=dev.expertbridge.api.AppearancePack.CAMERA;
 private DeathCameraPreference(){}
 public static byte[] encode(boolean enabled){return new byte[]{(byte)(enabled?1:0)};}
 public static boolean decode(byte[] raw){if(raw.length!=1||(raw[0]!=0&&raw[0]!=1))throw new IllegalArgumentException("death camera preference");return raw[0]==1;}
}
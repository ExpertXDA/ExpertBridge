package dev.expertbridge.avatar.mesh;
/** Already-normalized appearance settings, copied before delayed rendering. */
public final class HairSettingsInput {
 public final float hairAxisY,hairMotion,hairAngle;
 public final int hairBones;
 public HairSettingsInput(float axisY,float motion,float angle,int bones){
  if(!Float.isFinite(axisY)||axisY<0||axisY>8||!Float.isFinite(motion)||motion<0||motion>25||!Float.isFinite(angle)||angle< -35||angle>35||bones<2||bones>8)throw new IllegalArgumentException("Unnormalized hair settings");
  hairAxisY=axisY;hairMotion=motion;hairAngle=angle;hairBones=bones;
 }
}

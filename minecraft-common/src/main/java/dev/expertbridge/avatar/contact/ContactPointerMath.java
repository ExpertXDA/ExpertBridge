package dev.expertbridge.avatar.contact;
/** Original ScenePetClient.mouse + SceneTouchRuntime.move float rounding, with explicit bounds. */
public final class ContactPointerMath {
 private ContactPointerMath(){}
 public static float move(float cursor,double delta,double guiScale,double gain,boolean scaleAware){
  if(!Float.isFinite(cursor)||cursor< -1||cursor>1||!Double.isFinite(delta)||Math.abs(delta)>1000000||!Double.isFinite(guiScale)||guiScale<.25||guiScale>16||!Double.isFinite(gain)||gain<.00001||gain>.1)throw new IllegalArgumentException("Pointer bounds");
  double motion=delta/(scaleAware?guiScale:1)*gain;
  return Math.max(-1F,Math.min(1F,cursor+(float)motion));
 }
}

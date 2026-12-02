package dev.expertbridge.avatar.peer;
public final class TogetherMath {
 private TogetherMath(){}
 public static float smooth(double v){float t=(float)Math.max(0,Math.min(1,v));return t*t*(3-2*t);}
 public static float wrapDegrees(float v){v%=360;if(v>=180)v-=360;if(v< -180)v+=360;return v;}
 public static float lerpAngleDegrees(float w,float a,float b){return a+w*wrapDegrees(b-a);}
 public static float clamp(float v,float a,float b){return Math.max(a,Math.min(b,v));}
 public static float lerp(float w,float a,float b){return a+w*(b-a);}
}

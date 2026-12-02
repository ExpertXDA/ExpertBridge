package dev.expertbridge.core;
/** Stateless first-person blend. Weight is an already evaluated animation scalar, not a clock. */
public final class CameraFov {
 private CameraFov(){}
 public static double blend(double base,float minimum,Double weight){
  if(!Double.isFinite(base)||!Float.isFinite(minimum)||minimum<1||minimum>170||weight==null||!Double.isFinite(weight)||weight<0||weight>1)return base;
  return base+(Math.max((double)minimum,base)-base)*weight;
 }
}

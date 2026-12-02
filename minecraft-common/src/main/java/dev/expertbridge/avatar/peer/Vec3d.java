package dev.expertbridge.avatar.peer;
public final class Vec3d {
 public final double x,y,z; public static final Vec3d ZERO=new Vec3d(0,0,0);
 public Vec3d(double x,double y,double z){if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))throw new IllegalArgumentException("Nonfinite vector");this.x=x;this.y=y;this.z=z;}
 public Vec3d add(double a,double b,double c){return new Vec3d(x+a,y+b,z+c);} public Vec3d add(Vec3d v){return add(v.x,v.y,v.z);}
 public Vec3d subtract(Vec3d v){return add(-v.x,-v.y,-v.z);} public Vec3d subtract(double a,double b,double c){return add(-a,-b,-c);}
 public Vec3d multiply(double k){return new Vec3d(x*k,y*k,z*k);} public double lengthSquared(){return x*x+y*y+z*z;}
 public double length(){return Math.sqrt(lengthSquared());} public double horizontalLength(){return Math.sqrt(x*x+z*z);}
 public double squaredDistanceTo(Vec3d v){return subtract(v).lengthSquared();} public double distanceTo(Vec3d v){return Math.sqrt(squaredDistanceTo(v));}
 public Vec3d normalize(){double n=length();return n<1e-4?ZERO:multiply(1/n);} public Vec3d lerp(Vec3d v,double t){return new Vec3d(x+(v.x-x)*t,y+(v.y-y)*t,z+(v.z-z)*t);}
}

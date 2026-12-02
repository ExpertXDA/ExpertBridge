package dev.expertbridge.avatar.freetouch;
/** Finite immutable vector with source Minecraft float-trig rotateY semantics. */
public final class TouchVec {
 public final double x,y,z;private static final float[] SIN=new float[65536];static{for(int i=0;i<SIN.length;i++)SIN[i]=(float)Math.sin(i*Math.PI*2/65536);}
 public TouchVec(double x,double y,double z){if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))throw new IllegalArgumentException("Vector");this.x=x;this.y=y;this.z=z;}
 public TouchVec add(TouchVec o){return add(o.x,o.y,o.z);}public TouchVec add(double x,double y,double z){return new TouchVec(this.x+x,this.y+y,this.z+z);}public TouchVec subtract(TouchVec o){return add(-o.x,-o.y,-o.z);}public TouchVec multiply(double k){return new TouchVec(x*k,y*k,z*k);}public double lengthSquared(){return x*x+y*y+z*z;}public double length(){return Math.sqrt(lengthSquared());}public double squaredDistanceTo(TouchVec o){double x=o.x-this.x,y=o.y-this.y,z=o.z-this.z;return x*x+y*y+z*z;}public double distanceTo(TouchVec o){return Math.sqrt(squaredDistanceTo(o));}public TouchVec normalize(){double l=length();return l<1e-4?new TouchVec(0,0,0):new TouchVec(x/l,y/l,z/l);}
 public TouchVec rotateY(float a){float c=SIN[(int)(a*10430.378F+16384F)&65535],s=SIN[(int)(a*10430.378F)&65535];return new TouchVec(x*c+z*s,y,z*c-x*s);}
}

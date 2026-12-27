package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Type.*;
import static java.lang.Math.*;
import java.util.*;

/** Construction tools only. Each collection owns its layout, silhouette and motion. */
abstract class Atelier {
 final SkinArt a;
 final Mesh g;
 final double t,hit,use,show;
 final boolean low;
 final int metal;
 static final double[] CX={0,.79,1,1,.79,0,-.79,-1,-1,-.79},CZ={-1,-1,-.76,.76,1,1,1,.76,-.76,-1};
 static final int[] BOTH={-1,1};
 Atelier(SkinArt a){
  this.a=a;g=a.g;t=a.time;hit=sin(PI*a.hit);show=a.show;use=a.use;low=a.low;metal=a.edge;
 }
 abstract V held();
 abstract void worn(int bone);
 void ball(V p,double r,int c){a.bead(p,r,c);}
 void line(V p,V q,double w,int c){a.rod(p,q,w,c);}
 void box(V p,double x,double y,double z,double roll,int c){a.block(p,x,y,z,roll,c);}
 void quad(V a,V b,V c,V d,int rgb){g.quad(a,b,c,d,color(rgb,1));}
 void tri(V a,V b,V c,int rgb){g.triangle(a,b,c,color(rgb,1));}
 void hoop(V p,double r,double thick,double tilt,double spin,int c){a.arc(p,r,thick,tilt,spin,c);}
 void pipe(double w,int c,V... path){
  double[] r=new double[path.length];Arrays.fill(r,w);g.tube(List.of(path),r,low?4:7,color(c,1));
 }
 // Sweep a closed, faceted section along a curve. Positive and negative Z
 // ridges give the item a profile even when the viewer is edge-on.
 void leaf(V root,V bend,V end,double w,double depth,int face,int border){
  int steps=low?5:12;
  V[] last=null;
  for(int j=0;j<=steps;j++){
   double u=(double)j/steps;
   V mid=root.lerp(bend,u).lerp(bend.lerp(end,u),u);
   V axis=bend.sub(root).lerp(end.sub(bend),u).norm();
   V side=v(-axis.y(),axis.x(),0).norm();
   double f=pow(max(0,sin(u*PI)),.64)*(.67+.66*(1-u));
   V cross=side.mul(w*f),ridge=axis.cross(side).mul(depth*f);
   V[] strip={mid.sub(cross),mid.sub(cross.mul(.74)).add(ridge.mul(.43)),mid.add(ridge),mid.add(cross),mid.sub(ridge),mid.sub(cross.mul(.74)).sub(ridge.mul(.43))};
   if(last!=null)for(int k=0;k<6;k++){
    int next=(k+1)%6;
    quad(last[k],strip[k],strip[next],last[next],k==0||k==5?border:k==1||k==4?mix(face,border,.14):face);
   }
   last=strip;
  }
 }
 // Join arbitrary rectangular/octagonal courses around the vanilla joint.
 void course(double y,double height,double x,double z,double flare,double dip,int base,int trim){
  V[] prev=null;
  for(int i=0;i<3;i++){
   double f=i==0?0:i==1?.85:1;
   double d=1+flare*f;
   V[] ring=new V[10];
   for(int j=0;j<10;j++){
    double u=CX[j];
    double v=CZ[j];
    ring[j]=v(x*d*u,y-height*f-dip*(1-abs(u))*f,z*d*v*(1+.07*(1-abs(u))));
   }
   for(int j=0;j<10;j++){
    int b=(j+1)%10;
    if(prev!=null)quad(prev[j],prev[b],ring[b],ring[j],i==2?trim:j%5==1||j%5==3?mix(base,trim,.27):base);
    if(i!=1)tri(ring[j],ring[b],v(0,y-height*f,0),base);
   }
   prev=ring;
  }
 }
}

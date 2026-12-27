package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.Accessories.Mood.*;
import dev.expertbridge.appearance.common.Accessories.Mood;
import java.util.*;
import static java.lang.Math.*;

/** Local sign space, one unit is half the height of the animated glyph. */
final class MoodMarks {
 private final Mesh mesh;
 private final V center;
 private final int tint;
 private final double r,alpha,t,tilt;
 private final boolean small;
 private static final int INK=0x251936;
 MoodMarks(AccessoryArt art,Mood mood,V c,double size,double opacity){
  mesh=art.signal;tint=mood.rgb;alpha=opacity;t=art.p.mood==mood?art.p.emotionAge:art.t;
  small=art.low||size<.1;
  double imp=art.p.mood==mood?exp(-4*t)*sin(t*16):0;
  double lift=switch(mood){
   case FEAR->.39*imp+.05*sin(6*t);
   case JOY->.17*abs(sin(t*4));
   case AWKWARDNESS->.32-.59*smooth(.3,2.4,t);
   case PANIC->.13*sin(9*t);
   default->.055*sin(3*t);
  };
  center=c.add(v(0,lift*size,0));
  r=size*(.35+.65*opacity)*(1+.36*imp+(mood==ANGER?.096*sin(t*9):0));
  tilt=switch(mood){
   case CONFUSION->.26*sin(t*3);
   case FEAR->-.13+.18*imp;
   case PANIC->.11*cos(t*11);
   case DISPLEASURE->.13*cos(t*4);
   default->0;
  };
 }
 V pt(double x,double y,double z){return center.add(v(x,y,z).rotZ(tilt).mul(r));}
 void pearl(V c,double width,int rgb){
  int edges=small?5:9;
  mesh.sphere(c.sub(v(0,0,r*.088)),r*(width+.063),4,edges,color(INK,alpha),.28);
  mesh.sphere(c,r*width,4,edges,color(rgb,alpha),.33);
  if(!small)mesh.sphere(c.add(v(-.28,.41,.81).mul(width*r)),.24*r*width,3,5,color(0xfffaf0,alpha));
 }
 void stroke(double w,double... coords){stripe(w,tint,0,coords);}
 void stripe(double w,int rgb,double z,double... coords){
  // Dark bevel, coloured enamel and a thin ridge separated in depth.
  int n=coords.length/2;
  for(int layer=0;layer<(small?2:3);layer++){
   var path=new ArrayList<V>(n);double[] widths=new double[n];
   double radius=r*(layer==0?w+.067:layer==1?w:w*.24);
   for(int i=0;i<n;i++){
    path.add(pt(coords[i*2],coords[i*2+1]+(layer==2?w*.37:0),z+(layer==0?-.11:layer==1?0:w*.91)));
    widths[i]=radius;
   }
   int c=color(layer==0?INK:layer==1?rgb:mix(rgb,0xffffff,.82),alpha);
   mesh.tube(path,widths,small?5:8,c);
   for(int j:new int[]{0,n-1})mesh.sphere(path.get(j),radius,3,6,c);
  }
 }
 void draw(Mood mood){
  switch(mood){
   case JOY->{
    V at=pt(-.11,0,0);
    AccessoryArt.heart(mesh,pt(-.11,0,-.16),r*.995,INK,alpha);
    AccessoryArt.heart(mesh,at,r*.88,tint,alpha);
    mesh.sphere(pt(-.44,.32,.32),.119*r,4,7,color(0xfffcfb,alpha));
    AccessoryArt.heart(mesh,pt(.66,.62+.107*sin(t*7),.16),r*.39,0xff497e,alpha);
   }
   case EXCITEMENT->{
    for(int i=0;i<5;i++){
     V tip=v(0,r,0).rotZ(t*1.7+i*2*PI/5);
     V wide=tip.rotZ(PI/2).mul(.34),depth=v(0,0,r*.34),join=center.add(tip.mul(.32));
     mesh.quad(center,join.sub(wide),center.add(tip),join.add(wide),color(0xae612d,alpha));
     mesh.quad(join.sub(wide),center.add(depth),join.add(wide),center.add(tip),color(mix(tint,0xffffff,.19+.18*sin(t+i)),alpha));
    }
    V gleam=pt(.89,.71,.03);
    double glint=.145+.051*sin(5*t);
    for(int i=0;i<4;i++){
     V spike=v(0,r*glint*1.35,0).rotZ(PI*i/2);
     V w=spike.rotZ(PI/2).mul(.28);
     mesh.quad(gleam.sub(w),gleam.add(spike),gleam.add(w),gleam.add(v(0,0,r*.08)),color(0xfffcdd,alpha));
    }
   }
   case ANGER->{
    for(int i=0;i<4;i++){
     V u=v(0,1,0).rotZ(PI*i/2+.18),l=u.rotZ(PI/2);
     V one=u.add(l.mul(.17)),two=l.add(u.mul(.17)),mid=u.add(l).mul(.34+.054*sin(t*9));
     stroke(.135,one.x(),one.y(),mid.x(),mid.y(),two.x(),two.y());
    }
   }
   case EMBARRASSMENT->{
    for(int i=-2;i<=2;i++){
     double x=i*.41,h=.12*sin(t*5-i);
     stroke(.097,x-.13,h-.38,x+.13,h+.38);
    }
   }
   case SADNESS,AWKWARDNESS->{
    for(int i=0;i<(mood==SADNESS?2:1);i++){
     double x=mood==SADNESS?i-.5:0,y=mood==SADNESS?.12+.25*sin(2*t+i*2.7):0;
     double w=mood==SADNESS?.31:.46;
     V bottom=pt(x,y-.23,0);
     for(int layer=0;layer<2;layer++){
      double dz=layer==0?-.134:0;
      double width=layer==0?w+.067:w;
      V foot=pt(x,y-.23,dz);
      int c=color(layer==0?INK:tint,alpha);
      mesh.sphere(foot,r*width,4,9,c,.36);
      mesh.tube(List.of(foot,pt(x-.04,y+.092,dz),pt(x+.08,y+(layer==0?.998:.83),dz)),
       new double[]{r*width,r*width*.89,.001},9,c);
     }
     mesh.sphere(bottom.add(v(-.28,.34,.92).mul(w*r)),.24*r*w,3,6,color(0xf9fcff,alpha));
    }
   }
   case TIREDNESS->{
    for(int i=0;i<3;i++){
     double x=i*.66-.66,y=i*.53-.54+.12*sin(3*t-i),w=.19+.034*i;
     stripe(.083,tint,i*.16,x-w,y+w,x+w,y+w,x-w,y-w,x+w,y-w);
    }
   }
   case DISPLEASURE->{
    for(int i=0;i<6;i++)pearl(pt(.61*cos(i*PI/3),.31*sin(i*PI/3),-.17),.399+.038*sin(4*t+i),tint);
    stripe(.064,0x52315e,.4,-.54,-.22,.39,.27,-.32,.19,.52,-.14,-.17,-.28,.17,.23);
   }
   case CURIOSITY->{
    for(int i=0;i<3;i++)pearl(pt((i-1)*.76,.17*sin(6*t-i),0),.15+.09*smooth(.16*i,.31+.16*i,t),tint);
   }
   case FEAR,PANIC,CONFUSION->{
    if(mood!=CONFUSION){
     double x=mood==PANIC?-.51:0;
     stroke(.199,x,-.105,x+.03,.8);
     pearl(pt(x,-.682,.01),.191,tint);
     if(mood==FEAR)for(int s:new int[]{-1,1})stripe(.066,0xffedb5,0,.49*s,.49,.79*s,.73);
    }
    if(mood!=FEAR){
     double x=mood==PANIC?.46:0;
     stroke(.15,x-.39,.52,x-.23,.77,x+.17,.81,x+.38,.61,x+.37,.37,x+.04,.07,x,-.14);
     pearl(pt(x,-.682,0),.167,tint);
    }
   }
  }
 }
}

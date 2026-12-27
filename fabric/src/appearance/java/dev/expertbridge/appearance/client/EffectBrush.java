package dev.expertbridge.appearance.client;

import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.AuraArt.polar;
import dev.expertbridge.appearance.common.Preferences;

abstract class EffectBrush {
 final boolean low,tiny;
 final Timeline.Layer layer;
 final Mesh g,light,h;
 final Preferences.Quality q;
 EffectBrush(Preferences.Quality q,boolean tiny){
  this.q=q;this.tiny=tiny;low=q==Preferences.Quality.LOW;
  layer=new Timeline.Layer(new Timeline.Detail(q,tiny,0,1));g=layer.g;light=layer.light;h=layer.halo;
 }
 int n(int a,int b,int c){return q.count(a,b,c);}
 final int[] colors=new int[4];
 static final float[] UV={0,0,1,0,1,1,0,1};
 void ribbon(V a,V b,V c,V d,int ca,int cb,int cc,int cd){
  colors[0]=ca;colors[1]=cb;colors[2]=cc;colors[3]=cd;
  g.quadColors(a,b,c,d,UV,colors);
 }
 void stroke(V a,V b,double width,int c){
  V dir=b.sub(a),u=dir.cross(v(0,1,0)).norm().mul(width);
  if(abs(dir.y())>dir.len()*.98)u=v(width,0,0);
  g.quad(a.sub(u),b.sub(u),b.add(u),a.add(u),c);
  if(!tiny){V w=dir.cross(u).norm().mul(width);g.quad(a.sub(w),b.sub(w),b.add(w),a.add(w),c);}
 }
 void star(V p,double size,int rgb,double a){
  if(size<.001||a<.01)return;
  if(tiny||size<.028)g.spark(p,size,color(rgb,a));
  else{
   for(int k=0;k<2;k++){
    V width=polar(k*PI/2,size,0);
    V up=v(0,size*1.35,0);
    V left=p.sub(width),right=p.add(width),top=p.add(up),bottom=p.sub(up);
    for(int s:new int[]{-1,1}){
     V mid=p.add(width.mul(.19*s));
     V point=s<0?left:right;
     g.quad(point,p.add(up.mul(.17)).add(width.mul(.14*s)),top,mid,color(rgb,a));
     g.quad(point,mid,bottom,p.sub(up.mul(.17)).add(width.mul(.14*s)),color(rgb,a));
    }
   }
   light.spark(p,size*.51,color(rgb,a*.83));h.halo(p,size*3.1,color(rgb,a*.58));
  }
 }
 void blade(V p,double angle,double len,double width,double tilt,double bend,int rgb,double alpha){
  V last=p,edge=p;
  int seg=low?3:5;
  for(int j=1;j<=seg;j++){
   double u=(double)j/seg,w=width*pow(sin(u*PI),.61);
   V mid=p.add(v(u*len,len*bend*sin(u*PI),0).rotZ(tilt).rotY(-angle));
   V flank=polar(angle+PI/2,w,0);
   V a=mid.add(flank),b=mid.sub(flank);
   int high=color(mix(rgb,0xffefd0,u*.5),alpha);
   ribbon(last,edge,b,a,color(rgb,alpha),color(rgb,alpha),high,high);
   if(!low&&width>.051){
    V center=last.lerp(edge,.5).add(v(0,.002,0));
    V ridge=mid.add(v(0,.002,0));
    stroke(center,ridge,.0035,color(mix(rgb,0xfff0cc,.59),alpha*.67));
   }
   last=a;edge=b;
  }
 }
}

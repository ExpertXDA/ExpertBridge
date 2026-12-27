package dev.expertbridge.appearance.client;

import java.util.*;
import dev.expertbridge.appearance.common.*;
import static dev.expertbridge.appearance.common.Accessories.*;
import static dev.expertbridge.appearance.common.Accessories.Kind.*;
import static dev.expertbridge.appearance.common.Accessories.Mood.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;

/** Coordinates in blocks from the neck. Y up, positive Z towards the back. */
final class AccessoryArt extends EffectBrush {
 static final class Pose {
  double run,turn,jump,fall,land,fly,swim,sneak,sleep,hurt,attack,eat,stop,step;
  double room=1,ceiling=1,rear=1,armor,helmet,wind,view,combat,pet,beat,accent;
  double time,entry=12,exit=-1,sceneAge,emotionAge,emotionLength,strength=1,effects=1;
  void blend(Pose a,Pose b,double f){
   run=a.run+(b.run-a.run)*f;
   turn=a.turn+(b.turn-a.turn)*f;
   jump=a.jump+(b.jump-a.jump)*f;
   fall=a.fall+(b.fall-a.fall)*f;
   land=a.land+(b.land-a.land)*f;
   fly=a.fly+(b.fly-a.fly)*f;
   swim=a.swim+(b.swim-a.swim)*f;
   sneak=a.sneak+(b.sneak-a.sneak)*f;
   sleep=a.sleep+(b.sleep-a.sleep)*f;
   hurt=a.hurt+(b.hurt-a.hurt)*f;
   attack=a.attack+(b.attack-a.attack)*f;
   eat=a.eat+(b.eat-a.eat)*f;
   stop=a.stop+(b.stop-a.stop)*f;
   step=a.step+(b.step-a.step)*f;
   room=a.room+(b.room-a.room)*f;
   ceiling=a.ceiling+(b.ceiling-a.ceiling)*f;
   rear=a.rear+(b.rear-a.rear)*f;
   combat=a.combat+(b.combat-a.combat)*f;
   helmet=b.helmet;armor=b.armor;
  }
  int scene,pairs;
  Mood mood;
  Gear gear=Gear.EMPTY;
  Kind kind;
  int parts;
  boolean pair(int index){return (pairs&(1<<index))!=0;}
  double feel(Mood m){return mood!=m?0:smooth(0,.2,emotionAge)*(1-smooth(emotionLength-.38,emotionLength,emotionAge));}
  double clip(int code){return scene==code?strength*smooth(0,.5,sceneAge)*(1-smooth(kind.duration(code)*.001-.6,kind.duration(code)*.001,sceneAge)):0;}
 }
 final Pose p;V palm;
 final double t,enter,leave,amount,fold,back,swirl;
 final Mesh head=new Mesh(),signal=new Mesh();
 static final int[] SATIN={0xf2a9cc,0x9dc9f3,0x34313f,0xc7b1e9,0xeeeaf4};
 AccessoryArt(Pose pose,Preferences.Quality quality,boolean tiny){
  super(quality,tiny);p=pose;t=p.time;enter=clamp(p.entry*1000/p.kind.enter,0,1);leave=clamp(p.exit*1000/p.kind.exit,0,1);
  amount=smooth(0,1,enter)*(1-smooth(0,1,leave));fold=max(max(p.sneak,p.sleep),max(p.combat*.55,1-min(p.room,p.rear)));
  back=.18+p.armor;swirl=max(p.accent,.5+.5*sin(t*1.75));
  g.compact=head.compact=signal.compact=tiny;
 }
 int quads(){return g.quads()+head.quads()+signal.quads()+light.quads()+h.quads();}
 void build(){
  g.studioLight();head.studioLight();signal.studioLight();
  switch(p.kind){case ANGEL->angel();case FOX->fox();case ARMS->arms();case BOW->bow();case ICON->indicator();}
 }
 double pulse(){return p.feel(JOY)+p.feel(EXCITEMENT)+p.clip(3)*(p.kind==FOX?1:0)+p.eat;}
 void particle(V c,double r,int rgb,double a){
  if(!tiny&&a*p.effects>.003)light.spark(c,r,color(rgb,a*p.effects));
 }
 static V circle(double a,double r,double y){return v(cos(a)*r,y,sin(a)*r);}
 static int hue(double t){
  int[] colors={0xffa7cc,0x978bff,0x80caff,0x8dffe4,0xffefaa};
  int i=(int)floor(t);
  return mix(colors[floorMod(i,5)],colors[floorMod(i+1,5)],t-i);
 }
 // Bevelled, pointed feather cut from four longitudinal facets.
 void quill(Mesh mesh,V root,V tip,V width,V depth,int rgb,int edge,double alpha){
  var shoulder=root.lerp(tip,.33);var left=shoulder.sub(width);var right=shoulder.add(width);
  var ridge=shoulder.add(depth);var under=shoulder.sub(depth);
  V[] rim={left,ridge,right,under,left};
  for(int j=0;j<4;j++){
   int tint=color(mix(rgb,edge,j==0?.12:j==1?.45:j==2?.25:.62),alpha);
   mesh.quad(root,rim[j],tip,rim[j+1],tint);
  }
 }
 void angel(){new SeraphMantle(this).draw();}
 void fox(){new FoxPlume(this).draw();}
 void arms(){new AbyssalReach(this).draw();}
 void bow(){new SatinKnot(this).draw();}
 static void heart(Mesh mesh,V at,double r,int c,double alpha){
  V before=null;
  for(int i=0;i<=20;i++){
   double a=TAU*i/20;
   V tip=at.add(v(pow(sin(a),3),.8125*cos(a)-.3125*cos(2*a)-.125*cos(3*a)-.0625*cos(4*a),0).mul(r));
   if(i!=0)mesh.quad(before,at.add(v(0,0,r*.41)),tip,at.sub(v(0,0,r*.41)),color(mix(c,0xffedf2,.28+.24*sin(a)),alpha));
   before=tip;
  }
 }
 void indicator(){
  double s=p.sceneAge,over=p.clip(1),alt=.62+((p.gear.bits()&2)!=0?.12:0);
  V center=v(0,alt+.42*p.ceiling,0);
  if(over>0){
   double f=smooth(.94,3.24,s)*(1-smooth(4.94,5.81,s));
   if(s<1.6)symbol(CURIOSITY,center,.136,over*(1-smooth(.94,1.6,s)));
   for(int i=0;i<12;i++){
    double a=s*2.15+i*TAU/12;
    V pt=center.add(v(cos(a)*.78,sin(a)*.46,sin(2*a+s)*.43).mul(f));
    symbol(Mood.values()[i],pt,.084,over*smooth(1+i*.15,1.16+i*.15,s)*(1-smooth(5.2,5.68,s)));
   }
   if(s>5.3)symbol(EXCITEMENT,center,.16,over*smooth(5.3,5.68,s));return;
  }
  if(p.mood!=null)symbol(p.mood,center,.209,p.feel(p.mood));
  else if(enter<1||leave>0){
   double fade=leave>0?1-leave:sin(enter*PI);
   symbol(JOY,center,.16,fade);
   for(int i=0;i<3;i++)symbol(EXCITEMENT,center.add(circle(i*TAU/3+3*t,.23,.11)),.048,fade);
  }
 }
 void symbol(Mood mood,V c,double size,double alpha){
  if(alpha<.012)return;
  new MoodMarks(this,mood,c,size,alpha).draw(mood);
  signal.compact=true;
 }
}

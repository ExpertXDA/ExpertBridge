package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import java.util.List;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Theme.*;
import static java.lang.Math.*;

/** The handle or vanilla joint is the origin. Materials are selected from the current real stack. */
final class SkinArt extends EffectBrush {
 final Theme set;
 final Type type;
 final Material metal;
 final int shell,shadow,rim,glow,edge;
 final double time,use,hit,inspect,show,wave,fx,link;
 int links;
 boolean trails=true;
 double view,dive;
 boolean loaded;
 boolean connected(int index){return (links&(1<<index))!=0;}
 final boolean voided,cute,angel,star,maze;
 static final double TAU=2*PI;
 static final int[] SIDES={-1,1};
 SkinArt(Theme set,Type type,Material metal,int dye,Preferences.Quality q,double t,double use,double hit,double inspect,double wave,double fx,double link){
  super(q,q==Preferences.Quality.LOW);
  this.set=set;this.type=type;this.metal=metal;this.time=t;this.use=use;this.hit=hit;this.inspect=inspect;this.wave=wave;this.fx=fx;this.link=link;
  voided=set==VOID_LEGACY;cute=set==ABSOLUTE_CUTENESS;angel=set==SERAPH_SHARDS;star=set==STAR_FORGE;maze=set==IMPOSSIBLE_GEOMETRY;
  shell=switch(set){case VOID_LEGACY->0x39314c;case ABSOLUTE_CUTENESS->new int[]{0xf2a9cc,0xa6d5fd,0xc7b1e9}[dye];case SERAPH_SHARDS->0xfff6e5;case STAR_FORGE->0x37316d;case IMPOSSIBLE_GEOMETRY->0x65819a;};
  shadow=mix(shell,voided?0x030305:star?0x120f28:0x261835,voided?.85:.57);
  rim=voided?0x9389ac:cute?0xfff0f8:angel?0xdab582:star?0x9eb7fb:0xc2faef;
  glow=voided?0xf4f2ff:cute?0xfff6af:angel?0xa9eeff:star?0xffd791:0x94ffda;
  edge=metal==Material.FIXED?switch(type){case TRIDENT->0x65bdae;case MACE->0x9293ac;case SHEARS->0xe5e4d8;case ELYTRA->0xa79dca;default->0xb4875b;}:metal.rgb;
  show=smooth(.14,1.9,inspect)*(1-smooth(set.duration-1.6,set.duration-.18,inspect));
  g.studioLight();g.compact=low;
 }
 void rod(V a,V b,double r,int c){if(r>.0001)g.line(a,b,r,color(c,1));}
 void block(V at,double x,double y,double z,double roll,int c){g.box(at,v(x,y,z),v(0,0,roll),color(c,1));}
 void bead(V p,double r,int c){if(r>.0001)g.sphere(p,r,low?3:5,low?5:9,color(c,1),.3);}
 void spark(V p,double r){if(!low&&fx>0)light.spark(p,r,color(glow,fx));}
 void arc(V p,double r,double thick,double tilt,double spin,int c){
  int n=low?8:20;
  V a=p.add(v(r,0,0).rotZ(spin));
  for(int j=1;j<=n;j++){
   V b=p.add(v(r,0,0).rotZ(j*TAU/n).rotX(tilt).rotZ(spin));rod(a,b,thick,c);a=b;
  }
 }
 void frame(V p,double r,double spin,int c){
  for(int i=0;i<4;i++){
   V b=v(r,0,0).rotZ(spin+i*PI*.5);
   rod(p.add(b),p.add(b.rotZ(PI*.5)),r*.09,c);
  }
 }
 void crest(V p,double r){
  if(r<.002)return;
  r*=1+.04*sin(time*3)+.15*wave+.13*link;
  if(cute){
   AccessoryArt.heart(g,p,r,shell,1);
   if(!low)AccessoryArt.heart(g,p.add(v(0,.01,r*.35)),r*.62,0xffedfb,1);
  }else if(maze){
   frame(p,r,time*.55,rim);frame(p,r*.66,-time*.4,glow);
   block(p,r*.22,r*.22,r*.22,time,glow);
  }else if(star){
   bead(p,r*.53,glow);
   if(!low)for(int j=0;j<2;j++)arc(p,r,.007,1.03,time*.42+j*1.35,rim);
  }else if(angel){
   for(int i=0;i<4;i++){
    V a=v(r,0,0).rotZ(i*PI*.5);
    g.quad(p.add(a),p.add(a.rotZ(PI*.5)),p.add(v(0,0,r*.78)),p.add(a),color(i%2==0?glow:rim,1));
    g.triangle(p.add(a),p.add(a.rotZ(PI*.5)),p.sub(v(0,0,r*.78)),color(i%2==0?rim:glow,1));
   }
  }else{bead(p,r,shell);
   for(int side:SIDES){
    V eye=p.add(v(0,0,r*.946*side));
    block(eye,.19*r,.73*r,.155*r,-.28,glow);
    spark(eye,.29*r);
   }}
  spark(p,r*.24);
 }
 void tendril(V root,V end,double width,double strength,double phase){
  if(strength<.004)return;
  int n=n(6,12,24);var pts=new java.util.ArrayList<V>();double[] radii=new double[n+1];
  for(int j=0;j<=n;j++){
   double u=j/(double)n;V pt=root.lerp(end,u).add(v(.071*sin(phase+time*3-u*5),.09*cos(phase+time*2.7-u*4),.065*sin(phase+u*5)).mul(u));
   pts.add(root.lerp(pt,strength));radii[j]=width*(1-u*.97)*strength;
  }
  g.tube(pts,radii,low?4:6,color(shell,1));
 }
 void ribbonTail(V p,int side,double r){
  V last=p;
  for(int j=1;j<=9;j++){
   double u=j/9.;
   V next=p.add(v(side*r*(.5*u+.38*sin(time*3-u*5)*u),-r*u+.14*r*hit*sin(u*5),r*u*(.31+.3*sin(time*3-u*2))));
   V w=v(.032,.01,.011);
   g.quad(last.sub(w),last.add(w),next.add(w),next.sub(w),color(j%2==0?shell:mix(shell,rim,.3),1));last=next;
  }
 }
 Atelier collection(){
  return switch(set){
   case VOID_LEGACY->new VoidLegacy(this);
   case ABSOLUTE_CUTENESS->new LoveLetters(this);
   case SERAPH_SHARDS->new SeraphChoir(this);
   case STAR_FORGE->new StarForge(this);
   case IMPOSSIBLE_GEOMETRY->new Axiom(this);
  };
 }
 void held(){
   var design=collection();
   V hub=design.held();
   if(loaded&&type==Type.CROSSBOW){
    rod(v(0,-.076,.084),v(0,.592,.084),.012,0xc49563);
    design.leaf(v(0,.557,.084),v(0,.598,.084),v(0,.69,.084),.041,.018,0x535363,0xd4e2eb);
    for(int s:SIDES)design.leaf(v(0,.038,.084),v(.033*s,.01,.084),v(.036*s,-.067,.084),.021,.009,0xe9e5e2,0xffffff);
   }
   g.compact=true;
   if(!low&&links!=0)resonance(hub,true);
   if(show>.001)reveal(hub.lerp(v(0,.65,0),.42));
   if(trails&&!low&&hit>0&&fx>0){
    double strength=sin(PI*hit);
    for(int j=0;j<8;j++){
     V p=hub.add(v(.46,0,.03).rotZ(1.47+hit*2-j*.082));
     if(voided)bead(p,.024*strength*(1-j*.081),0x17141e);
     else if(cute&&j%3==0)AccessoryArt.heart(g,p,.038*strength,shell,1);
     else spark(p,.027*strength);
    }
   }
 }
 void tesseract(V p,double r){
  V[][] verts=new V[2][8];
  for(int j=0;j<2;j++)for(int i=0;i<8;i++){
   double a=r*(j==0?.66:.34+.1*sin(time));
   V v=p.add(v(i%2==0?a:-a,(i&2)==0?a:-a,i<4?a:-a).rotY(time*.6).rotX(time*.44+j*.24));
   verts[j][i]=v;
   for(int mask:new int[]{1,2,4})if((i&mask)!=0)rod(v,verts[j][i^mask],.013,j==0?edge:rim);
   if(j==1)rod(v,verts[0][i],.006,glow);
  }
  bead(p,r*.2,glow);
 }
 void reveal(V p){
  if(voided){
   for(int j=0;j<n(3,5,8);j++)tendril(p,p.add(v(.4,0,0).rotZ(time*.5+j*2.39)),.036,show,j);
   bead(p,.127*show,glow);
  }else if(cute){
   for(int i:SIDES){
    V last=p;
    for(int j=1;j<=24;j++){
     double a=j/24.;V next=p.add(v(.23*cos(a*8+time*3+i*PI*.5),.78*(a-.5),.23*sin(a*8+time*3+i*PI*.5)).mul(show));
     V w=v(.014,.032,0);g.quad(last.sub(w),last.add(w),next.add(w),next.sub(w),color(i<0?shell:rim,show));last=next;
    }
    AccessoryArt.heart(g,last,.075*show,shell,show);
   }
  }else if(angel){
   for(int j=0;j<3;j++)arc(p,.3*show,.009*show,1.08,time+j*PI/3,rim);
   crest(p,.089*show);
  }else if(star){
   for(int j=0;j<3;j++){
    double r=(.21+j*.108)*show,a=j*.96+.27*time;
    arc(p,r,.006*show,1.07,a,rim);
    bead(p.add(v(r,0,0).rotZ(time*(1+j*.41)).rotX(1.07).rotZ(a)),(.037+j*.009)*show,new int[]{0x7dc7ff,0xd78de5,0xffd791}[j]);
   }
   for(int j=0;j<24;j++)spark(p.add(v(j*.015*show,0,.09).rotZ(j*1.07+time)),.023*show);
  }else tesseract(p,.43*show);
 }
 void worn(int bone){
  collection().worn(bone);
  g.compact=true;
  armorEffects(bone);
 }
 void armorEffects(int bone){
  if(!low&&links!=0&&(bone==1||bone==0))resonance(bone==1?v(0,-.268,-.24):v(0,.483,-.33),false);
  if(wave>0&&!low&&bone==1&&fx>0){
   V p=v(0,-.29,-.238);
   for(int i:SIDES){
    if(cute)AccessoryArt.heart(g,p.add(v(i*.31*wave,.36*wave,.012)),.095*wave,shell,fx*wave);
    if(angel)for(int j=0;j<3;j++)new SeraphChoir(this).facet(p,p.add(v(i*(.32-.043*j)*wave,(.32-.15*j)*wave,0)),.033*wave,.017*wave,rim);
    if(voided)tendril(p,p.add(v(.4*i*wave,-.33*wave,0)),.06*wave,wave,i);
    if(star)arc(p,.284*wave,.01*wave,.86,time*.45+i,rim);
    if(maze)frame(p,.28*wave,time*i,glow);
   }
  }
  if(wave>0&&!low)for(int j=0;j<6;j++){
   V p=v(.28*cos(j*2.4+time),-.42+j*.112,.26*sin(j*2.4+time));
   spark(p,.044*wave);
  }
 }
 void resonance(V center,boolean hand){
  if(fx<=0)return;
  for(int i=0;i<5;i++)if(connected(i)){
   double a=time*(1+i*.15)+i*1.8;
   if(voided){
    if(i==0&&hand)for(int s:SIDES)tendril(center,center.add(v(.122*s,.38,.07)),.019,.72,s);
    if(i==1&&!hand)for(int j=0;j<4;j++){
     double u=(time*.51+j*.25)%1;
     bead(center.add(v(.46*cos(j*2.4)*u,-.36*u,-.28*u)),.035*sin(PI*u),shell);
    }
    if(i==2&&hand)crest(center.add(v(.13*sin(a),.25,.072)),.057);
    if(i==3)arc(center,.09+.025*cos(time*2.5),.008,0,0,glow);
   }
   if(cute){
    if(i==0)for(int s:SIDES)ribbonTail(center,s,.19);
    if(i==1&&hand&&show>0)AccessoryArt.heart(g,center.add(v(0,.42*show,.072)),.081*show,shell,show);
    if(i==2)for(int j=0;j<3;j++)spark(center.add(v(.134,0,.01).rotZ(a+j*TAU/3)),.033);
    if(i==3&&hand)for(int j=0;j<5;j++)block(center.add(v(.16,.29+.23*sin(a+j),0).rotY(a+j*2.4)),.033,.013,.024,a+j,shell);
   }
   if(angel||maze){
    int window=angel?1:0;
    V pivot=center.add(v(0,.035*sin(a),0));
    if(i==window)frame(pivot,.137,.785*floor(time*.5)+.785*smooth(.25,.97,(time*.5)%1),glow);
    if(i==1-window)for(int s:SIDES)block(pivot.add(v(.145*s,.09*sin(a),.01)),.019,.057,.019,.785,rim);
    if(i==2)frame(pivot,.127,-a*.52,rim);
    if(maze&&i==3)for(int j=0;j<2;j++)arc(pivot,.12-j*.047,.008,.3,a+j,glow);
   }
   if(star){
    V tip=center.add(v(.16+.022*i,0,.028).rotZ(a).rotX(i*.24));
    if(i==0&&hand)bead(tip,.024,glow);
    if(i==1){rod(center,tip,.004,rim);bead(tip,.018,glow);}
    if(i==2&&trails)for(int j=0;j<8;j++)spark(tip.add(v(.042*sin(a+j),0,j*.06)),.025-.002*j);
    if(i==3)arc(center,.19,.007,1.3,a*.5,glow);
   }
   if(cute&&i==4||angel&&i==3)for(int j=0;j<6;j++){
    V p=center.add(v(.038*(j-2.5),.062+.013*sin(a+j),-.02));
    bead(p,.014,mix(0x71edee,0xe68af5,.5+.5*cos(a-j*.64)));
   }
  }
 }
 static void sceneAccent(SkinCue cue,String id,double age,double duration,com.mojang.blaze3d.vertex.PoseStack pose,net.minecraft.client.renderer.SubmitNodeCollector out){
  boolean death=id.startsWith("death.");
  double u=death?smooth(0,duration*.67,age):1-smooth(duration*.39,duration*.95,age);
  double fade=smooth(0,.19,u)*(1-smooth(.81,1,u))*cue.intensity()*.01;
  if(fade<.005)return;
  var art=new SkinArt(cue.theme(),Type.CHESTPLATE,Material.IRON,0,Preferences.Quality.MEDIUM,age,0,0,-1,0,fade,0);
  V prev=null;
  for(int i=0;i<18;i++){
   double a=i*2.4+u*3,r=.3+u*(.29+.17*cos(i));
   double y=.28+1.39*(i%9)/9.;
   V p=v(r*cos(a),art.voided?y*(1-u):y+u*(art.angel?1.31:.33*sin(i)),r*sin(a));
   if(art.voided)art.bead(p,.056*fade,art.shell);
   if(art.angel){
    art.block(p,.022*fade,.063*fade,.016*fade,a,0xd7e9ff);
    if(!death)art.rod(p,v(.27*cos(a),y,.27*sin(a)),.004*fade,art.rim);
   }
   if(art.cute)art.block(p,.047*fade,.014*fade,.029*fade,a,art.shell);
   if(art.star&&prev!=null&&i%3!=0)art.rod(p,prev,.003*fade,art.rim);
   if(art.maze&&i%2==0)art.frame(p,.066*fade,a,death?art.glow:0xffdd93);
   art.spark(p,.044*fade);prev=p;
  }
  SkinWorld.submit(art,pose,out,15728880,false);
 }
}

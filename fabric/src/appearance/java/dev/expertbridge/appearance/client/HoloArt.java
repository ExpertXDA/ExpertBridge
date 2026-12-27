package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.AuraArt.polar;
import static dev.expertbridge.appearance.common.Holograms.*;

final class HoloArt extends EffectBrush {
 static final double TAU=2*PI;
 final Kind kind;
 final long seed;
 final double t,clock,in,out,age;
 final int event,links;
 final Look look;
 final double view;
 HoloArt(Kind kind,long seed,Look look,Preferences.Quality q,boolean tiny,double t,Phase phase,double entry,double exit,int links,double view){
  super(q,tiny);this.kind=kind;this.seed=seed;this.look=look;this.t=t;clock=phase.clock();age=phase.elapsed();event=phase.event();this.links=links;this.view=view;
  in=entry;out=exit;g.compact=light.compact=tiny;
 }
 boolean has(int i){return (links&(1<<i))!=0;}
 double beat(int i,double a,double b,double c,double d){return event==i?smooth(a,b,age)*(1-smooth(c,d,age)):0;}
 static double cycle(double t,double period){return t-period*floor(t/period);}
 static V axis(V p,double x,double z){return p.rotX(x).rotZ(z);}
 static V direction(double a,double b){return polar(a,cos(b),sin(b));}
 int count(int l,int m,int h){return tiny?max(1,l/3):n(l,m,h);}
 void arc(V p,double r,double thick,double rx,double rz,int col,int steps){
  if(tiny)steps=min(steps,r>.6?24:12);
  V last=p.add(axis(v(r,0,0),rx,rz));
  for(int j=1;j<=steps;j++){V next=p.add(axis(polar(TAU*j/steps,r,0),rx,rz));stroke(last,next,thick,col);last=next;}
 }
 void orb(V p,double radius,int rgb,double alpha){
  if(radius<.001||alpha<.005)return;
  g.sphere(p,radius,tiny?(radius<.11?2:3):low?4:7,tiny?(radius<.11?4:5):low?7:12,color(rgb,alpha),.54);
 }
 void flare(V p,double r,int rgb,double alpha){h.halo(p,r,color(rgb,alpha));light.spark(p,r*.19,color(rgb,alpha));}
 void build(double alpha,int bounds){
  switch(kind){
   case POCKET_UNIVERSE->universe();
   case VOID_HEART->heart();
   case CLOUD_GARDEN->garden();
   case IMPOSSIBLE_WINDOW->window();
   case CHRONOSPHERE->chrono();
  }
  double scale=smooth(0,.55,in)*(1-smooth(3.35,4,out));
  double glow=look.glow()*.01*(look.reduced()?.46:1);
  g.envelope(kind,scale,alpha);light.envelope(kind,scale,alpha*(.45+.55*glow));h.envelope(kind,scale,alpha*glow);
  if(bounds!=0){
   int c=color(bounds,.88);
   if(kind==Kind.IMPOSSIBLE_WINDOW){
    for(int a:new int[]{-1,1})for(int b:new int[]{-1,1}){
     g.line(v(a*1.5,b*1.5,-.75),v(a*1.5,b*1.5,.75),.012,c);
     g.line(v(a*1.5,-1.5,b*.75),v(a*1.5,1.5,b*.75),.012,c);
     g.line(v(-1.5,a*1.5,b*.75),v(1.5,a*1.5,b*.75),.012,c);
    }
   }else{
    for(int i=0;i<3;i++)arc(ZERO,kind.radius,.012,i==1?PI/2:0,i==2?PI/2:0,c,56);
   }
  }
 }
 int quads(){return g.quads()+light.quads()+h.quads();}
 void submit(PoseStack pose,SubmitNodeCollector out){
  g.submit(pose,out.order(5),Timeline.WHITE);
  light.submit(pose,out.order(6),Timeline.WHITE,true);
  h.submit(pose,out.order(9),Timeline.GLINT,true);
 }
 static V planet(int i,double t,long seed){
  double a=i*2.39+rand(seed,i,3)*.65+t*(.43-.051*i);
  return axis(polar(a,.61+.256*i,0),.55*sin(i*2.3),.5*cos(i*3.1));
 }
 void galaxy(V p,int i,double r,double merge){
  flare(p,r*.56,0xffddb4,.96);orb(p,r*.105,0xffefd7,.99);
  int steps=count(10,18,33);
  for(int arm=0;arm<3;arm++){
   V prev=p;
   for(int j=1;j<=steps;j++){
    double u=(double)j/steps,a=t*(.39+i*.06)+arm*TAU/3+u*5.2;
    V pos=p.add(axis(polar(a,r*u,r*.04*sin(a)),.35+i*.55+merge,i*1.6+t*.08));
    int rgb=mix(0xffe6be,arm==0?0xe8a6df:0x83b9ff,u*1.3);
    stroke(prev,pos,r*.064*(1.15-u),color(rgb,.81-.4*u));
    h.halo(pos,r*.18,color(rgb,.2*(1-u)));light.spark(pos,r*.047,color(rgb,.88));prev=pos;
   }
  }
 }
 void universe(){
  double form=smooth(.8,3,in)*(1-smooth(.2,3.8,out)),orbits=smooth(3.1,5,in)*(1-smooth(0,3,out));
  double nova=beat(0,0,2,3,7),hole=beat(1,0,2,9,12),disk=beat(1,2,5,9,12),merge=beat(2,0,8,11,15);
  double sun=(.035+.285*smooth(1.3,3.5,in))*(1-.89*smooth(2,3.7,out))*(1+.033*sin(t*3));
  light.sphere(ZERO,sun,9,16,color(0xffcc79,1));flare(ZERO,sun*1.94,0xffb05b,.74);
  for(int i=0;i<count(8,28,72);i++){
   double a=i*2.4+t*.6;
   V pt=direction(a,asin(2*rand(seed,i,4)-1)).mul(sun);
   light.spark(pt,sun*(.08+.05*sin(a*3)),color(i%2==0?0xfff8cc:0xff9c51,.91));
   if(i%6==0)stroke(pt,pt.rotY(.36).mul(1.15+.09*sin(i+t*2)),sun*.026,color(0xffb466,.86));
  }
  int[] palette={0x8bcfff,0xc991cc,0x542a45,0x357ac6,0x61b196,0xe3ad70};
  int moons=n(2,4,8);
  for(int i=0;i<6&&orbits>.01;i++){
   V p=planet(i,t,seed).mul(orbits);
   double r=(switch(i){case 1->.192;case 5->.225;case 2->.091;default->.125;})*orbits;
   orb(p,r,palette[i],1);h.halo(p,r*1.6,color(palette[i],.34));
   if(!tiny)arc(ZERO,(.61+.256*i)*orbits,.003,.55*sin(i*2.3),.5*cos(i*3.1),color(0xa6cfff,.24),48);
   for(int j=0;j<count(5,16,30);j++){
    double a=j*2.399+t*(.7+.05*i),b=asin(2*rand(seed,i*40+j,2)-1);
    int rgb=switch(i){case 2->0xff7632;case 4->j%2==0?0xffabd3:0x97e185;case 5->0x965566;default->0xf1edff;};
    V dot=p.add(direction(a,b).mul(r*1.02));
    if(i==0&&j%3==0)g.box(dot,v(.012,.024,.012).mul(orbits),v(a,b,0),color(rgb,.92));
    else stroke(dot,p.add(direction(a+.42,b+(i==2?.25:.05)*sin(j)).mul(r*1.02)),r*(i==2?.045:.085),color(rgb,.85));
   }
   if(i==1||i==5)for(int j=0;j<(low?1:3);j++)arc(p,r*(1.35+j*.21),r*.061,.4,-.54,color(j==1?0xb880db:0xffdcaf,.8),24);
   for(int j=i;j<moons;j+=6){
    V m=p.add(axis(polar(t*(.9+.08*j)+j*2.5,r*(j>=6?2.45:i==1||i==5?2.07:1.55),0),i+1,j));
    orb(m,.038*orbits,0xdedff5,1);
   }
  }
  for(int i=0;i<n(1,2,3)&&form>.01;i++){
   V p=polar(i*2.3+.1*t,1.33,i==2?-1.26:1.04).lerp(v(0,1.19,0),i<2?merge:0).mul(form);
   galaxy(p,i,form*(.48+.12*merge),merge);
  }
  for(int i=0;i<n(1,2,4);i++)for(int j=0;j<count(6,18,36);j++){
   double u=j*.23+i*2.2,a=i*1.56+j*.045+.065*t;
   V pt=polar(a,1.42+.32*cos(u),.88*sin(u*.46+t*.14)).mul(form);
   h.halo(pt,.48*form,color(i%2==0?0x8878f5:0xdc85d9,has(2)?.105+.04*sin(t*3):.076));
  }
  V center=v(-.86,.89,.41).mul(form),last=ZERO;
  int bright=n(15,30,60);
  for(int i=0;i<bright+count(30,100,250);i++){
   V p=direction((i<15?i/5*2.1+i%5*.31:i*2.4)+.014*t,asin((rand(seed,i,2)*2-1)*(i<15?.32:1))).mul((1.6+.78*rand(seed,i,1))*form);
   if(disk>0&&i>=bright)p=p.lerp(center.add(axis(polar(t*3+i,.29+.57*rand(seed,i,5),0),.46,.51)),beat(1,4,8,9,12)*smooth(1.98,.8,p.sub(center).len()));
   if(i%5!=0&&i<5*n(0,1,3))stroke(last,p,.004,color(0xaccaff,.42*smooth(-.2,.7,sin(t*.61+i/5))));
   last=p;double size=(i<bright?.022:.009)*(1+.3*sin(t*2+i))*form;
   if(i==0&&event==0){
    flare(p,.49*nova,0xffe4bc,.9);orb(p,.18*nova,0xfff7ed,.98);
    orb(p,.56*smooth(3,6,age),0xf0a3de,beat(0,3,4,5,7)*.32);h.halo(p,.72,color(0x83b9ff,beat(0,5,6,7,8)*.6));
   }
   if(i<bright&&!tiny)star(p,size*1.64,0xf4f7ff,.95);else light.spark(p,size,color(0xe4caff,.84));
  }
  if(hole>0){
   orb(center,.25*hole,0x130e2f,1);
   for(int i=0;i<5;i++)arc(center,(.28+.07*i)*disk,.019,.46,.51,color(i%2==0?0xf8a780:0xab8bfc,.73),36);
  }
  for(int i=0;i<(low?1:2);i++)for(int j=0;j<count(7,14,24);j++){
   V p=axis(polar(t*(.84+.25*i)+i*PI-j*.022,2.13,0),1.25+i,1-i*.9).mul(form);
   flare(p,(j==0?.23:.12)*form,0xa7ddff,1-j/(double)count(7,14,24));
  }
 }
 void heart(){
  double open=beat(0,1.5,3,5,7),whirl=beat(1,1,5,8,10),split=beat(2,2,5,8,12);
  double body=smooth(.8,2.8,in)*(1-smooth(1.3,3.4,out)),grow=smooth(2,5,in)*(1-smooth(.15,2.2,out));
  double lift=.052*sin(t*1.6),pulse=.74*(1+.044*sin(t*2.5)+.013*sin(t*5));
  V p=v(0,lift,0);double spin=t*.21+split*2.6+whirl*3.9;
  light.sphere(p,.31*(1+.08*sin(t*4))*(1+.21*open),10,18,color(0xf4f2ff,.99));flare(p,.68,0xeee8ff,.81);
  int m=count(4,7,11);
  for(int i=0;i<6;i++){
   double a=spin+TAU*i/6;
   V off=polar(a,.48*open+.76*split,.27*split*sin(i*3+t)+(i%2==0?1:-1)*(.89*open+.69*split));
   V prev[]=new V[m+1];
   for(int j=0;j<=2*m;j++){
    double b=PI*(j/(2.*m)-.5);V edge=null,last=null;
    for(int l=0;l<=m;l++){
     double u=(double)l/m-.5;
     double ang=a+u*(1.04-.009*sin(2*t+i)-.1*open)+.13*sin(3*b+t);
     V pt=direction(ang,b).mul(1-.45*open-.24*split).mul(pulse+.023*sin(4*ang+t*2+b*3)+.014*cos(6*b-t)).rotZ(split*.68).add(off).mul(body).add(p);
     if(l>0&&j>0){
      int rgb=mix(0x030305,0x403a48,pow(max(0,sin(ang*3+b*2+t*.9)),5)*.8+.15);
      ribbon(last,prev[l],pt,edge,color(rgb,1),color(rgb,1),color(mix(rgb,0x403a48,.16),1),color(rgb,1));
     }
     if(j>0&&(l==0||l==m))stroke(prev[l],pt,.007,color(0xf4f2ff,.35+.72*max(beat(0,0,1.5,5,8),beat(2,0,2,8,12))));
     edge=pt;last=prev[l];prev[l]=pt;
    }
   }
   if(open+split>.001)g.line(p,p.add(off.mul(body)),.053,color(0x17141c,.88));
  }
  int arms=n(4,6,8),sides=tiny?3:low?4:6;
  for(int i=0;i<arms+n(0,3,6)&&grow>.001;i++){
   int steps=count(8,16,32);
   var path=new ArrayList<V>();var widths=new double[steps+1];
   double phase=i*2.4+t*(has(1)?1.2:.81),len=(i<arms?1:.51)*grow*(.72+.28*sin(.71*t+i*3));
   for(int j=0;j<=steps;j++){
    double u=(double)j/steps,s=u*len;
    double a=i*2.4+t*.21+s*(1.01+whirl*2.9+out*.59)+.53*s*sin(phase-s*3);
    double b=.79*sin(i*2.39+phase*.27)+.68*s*cos(phase-4*s);
    double r=(.64+s*(1.16+.1*open)+.11*sin(s*6+phase)*s)*body;
    path.add(p.add(direction(a,b).mul(r)));widths[j]=(.009+(i<arms?.131:.066)*pow(1-u,1.28))*(1+.13*sin(phase-5*u))*grow;
   }
   g.tube(path,widths,sides,color(i<arms?0x221f29:0x47424b,.99));
   if(!low)for(int j=1;j<=steps;j++)stroke(path.get(j-1).add(v(0,widths[j-1]*.83,0)),path.get(j).add(v(0,widths[j]*.83,0)),widths[j]*.14,color(0x665d71,.64));
  }
  for(int i=0;i<count(6,16,35);i++){
   double u=sin(t*.72+i),a=i*2.4+t*.4+whirl*4;
   V at=direction(a,(1-whirl)*sin(i*.86)+.42*u).mul((.68+.86*u*u)*(.4+.6*(1-smooth(1,3,out)))+.38*(1-body));
   double r=.025+.046*rand(seed,i,3);
   orb(at,r,0x211c28,.99);orb(at.add(direction(a,.3).mul(r*.71)),r*.6,0x41384b,.96);
  }
 }

 void garden(){
  double day=cycle(t,120),sun=smooth(0,15,day)*(1-smooth(60,75,day)),wind=beat(0,0,2,6,8),rain=beat(1,0,3,9,12),swarm=beat(2,0,2,6,10);
  double island=smooth(0,2,in)*(1-smooth(1.7,3.8,out)),grow=smooth(1.6,3.6,in)*(1-smooth(.5,2,out));
  double air=(.026+wind*.086)*sin(t*1.9);
  V base=v(0,-.071+.026*sin(t*1.2),0);
  int grass=mix(0x498795,0xa8d9a5,sun),pink=mix(0x967fca,0xf2a9cc,sun);
  for(int i=0;i<n(8,14,21);i++){
   double a=TAU*i/n(8,14,21),height=.18+.24*rand(seed,i,3);
   V pt=base.add(polar(a,.44+.06*sin(i*3),-.14-.35*(1-island)).mul(island));
   g.box(pt,v(.143,height*.51,.135).mul(island),v(.11,-a,.14),color(mix(0x574965,0xb0a1b5,rand(seed,i,1)),1));
   if(!low){
    V tip=pt.add(v(.01,-height,.02));g.line(pt,tip,.012,color(0x643e4c,1));
    g.box(tip,v(.023,.062,.025).mul(island),v(.2,a,.26),color(0x97e9f9,.8));
   }
  }
  g.sphere(base.add(v(0,-.23,0)),.274*island,5,8,color(0x82748e,1));
  g.disc(base,.615*island,0,26,color(grass,1));
  for(int i=0;i<count(8,19,31);i++){
   double a=i*2.4;
   V pt=base.add(polar(a,.56*island,-.033));orb(pt,.121*island,grass,1);
   blade(pt,a,.16*grow,.024,1.3+air,.33,grass,grow);
  }
  V root=base.add(v(-.23,0,-.14)),crown=root.add(v(.12+air,.48,.06).mul(grow));
  if(grow>.01){
   g.tube(List.of(root,root.add(v(-.042,.16,.03).mul(grow)),root.add(v(.09,.31,0).mul(grow)),crown),new double[]{.072,.053,.035,.021},6,color(0x734553,1));
   for(int i=0;i<count(5,9,14);i++){
    V end=crown.add(polar(i*2.4,.285*sqrt((i+.5)/count(5,9,14)),.092*cos(i)+.026*sin(t*2+i)).mul(grow));
    g.line(root.lerp(crown,.51),end,.021*grow,color(0x734553,1));
    orb(end,.163*grow,mix(pink,0xffd5ec,.41+.26*sin(i+t)),1);
    if(!low)for(int j=0;j<6;j++)orb(end.add(direction(i+j*1.57,.34*sin(j+t)).mul(.132*grow)),.063*grow,j%2==0?0xffcadc:pink,.96);
   }
  }
  for(int i=0;i<n(6,12,18);i++){
   double a=1.27+i*5./n(6,12,18),size=grow*(has(1)?1:.68+.26*sun+.06*sin(t*2+i));
   V start=base.add(polar(a,.36+.22*rand(seed,i,1),.01)),bud=start.add(v(air,.114+.075*rand(seed,i,2),0).mul(grow));
   if(size<.01)continue;
   g.line(start,bud,.009,color(0x579672,1));
   for(int j=0;j<(tiny?2:5);j++)blade(bud,a+j*TAU/5,.068*size,.026*size,i%4==2?-.7:.3+air,.23,TrailArt.FLOWERS[i%4],grow);
   light.spark(bud,.024*size,color(0xffde80,grow));
  }
  V pool=base.add(v(.283,.102,.231));double water=smooth(3,4.9,in)*(1-smooth(0,1.6,out));
  if(water>.01){
   light.pond(pool,.246*water,t,4,20,color(mix(0xa5ddf2,0xe8efff,1-sun),.84));
   light.ring(pool.add(v(0,.012,0)),.22*cycle(t,1),.008,TAU,24,color(0xfffeff,.4+rain*.52));
   if(has(3)&&sun<.4)for(int j=0;j<11;j++)orb(pool.add(polar(.56+j*.36,.092,.028)),.008+.015*sin(j*.31),0xfffce4,.95);
   for(int i=0;i<(low?2:5);i++){
    V prev=pool.add(v(.045*i-.09,.012,.06));
    int steps=count(8,16,24);
    for(int j=1;j<=steps;j++){
     double u=(double)j/steps;
     V pt=pool.add(v(.045*i-.09+.019*sin(u*12-t*4+i),-.664*pow(u,2.85)*water,.414*sin(u*1.88)));
     V w=v(.033,0,0);int c=color(mix(0x73c1e6,0xf1ffff,.55+.42*sin(t*6-u*18+i)),.83*water*(1-smooth(.63,1,u)));
     if(i%2==0)light.quad(prev.sub(w),prev.add(w),pt.add(w),pt.sub(w),c);
     ribbon(prev.sub(w),prev.add(w),pt.add(w),pt.sub(w),c,c,c,c);prev=pt;
    }
    h.halo(prev,.18,color(0xe4f8ff,.41*water));
   }
  }
  for(int i=0;i<n(1,2,4);i++){
   double a=t*.22+i*1.57;
   V p=polar(a,.67,.23*sin(a*2)-.18).lerp(polar(a,.38,.63),rain).mul(1-.68*smooth(0,3,out));
   for(int j=-1;j<2;j++)orb(p.add(v(j*.12,0,0)),.184-.05*abs(j),0xe8f0ff,.77);
   for(int j=0;j<(low?2:9);j++){
    double u=cycle(t*1.62+j*.17,1);
    V at=p.lerp(pool.add(polar(j,.19,.01)),u);stroke(at,at.add(v(0,.043,0)),.006,color(0xbde9ff,.22+.64*rain));
   }
  }
  double rainbow=beat(1,9,10,11,12);
  if(rainbow>0)for(int j=0;j<5;j++)for(int i=0;i<24;i++){
   double r=.69+.024*j;V at=v(0,.018,-.22);
   stroke(at.add(polar(i*PI/24,r,0).rotX(-PI/2)),at.add(polar((i+1)*PI/24,r,0).rotX(-PI/2)),.014,color(new int[]{0xab89ea,0x71c8fc,0x81edaf,0xffe890,0xffa4af}[j],rainbow*.71));
  }
  for(int i=0;i<count(6,15,30);i++){
   double a=i*2.4+t*(.81+wind*.78),u=cycle(t*.32+i*.211,1);
   V p=crown.add(polar(a,.22+.42*u,-.67*u+wind*.21));
   blade(p,a,.072,.026,sin(a*4),.15,pink,sin(PI*u)*smooth(1,2,in));
  }
  for(int i=0;i<n(0,1,3);i++){
   V p=polar(t*1.3+i*2.3,.51,.28+.15*sin(t*3+i));
   for(int s:new int[]{-1,1})blade(p,t+(s==1?0:PI),.094,.04,.65+.63*sin(t*13+i),.13,i==1?0xffbe55:0xd9c4ff,sun*grow);
  }
  if(sun<1){
   for(int j=0;j<14;j++)orb(v(.48,.52,-.21).add(polar(j*.295+.51,.118,0).rotX(-PI/2)),.008+.021*sin(j*.24),0xfffada,1-sun);
   for(int i=0;i<n(3,8,15);i++){
    V pos=polar(t+i*2.4,.54,.27+.22*sin(t*2+i)).lerp(polar(t*3+i*1.8,.31,i*.044),swarm);
    flare(pos,.091,0xffef89,(1-sun)*(.71+.25*sin(5*t+i)));
   }
  }
 }
 void window(){new ImpossibleWindow(this).build();}
 void gear(V p,int teeth,double angle,double scale,int brass){
  double r=teeth*.012*scale;
  if(tiny){
   // A continuous bevel keeps the wheel readable when teeth project to subpixels.
   int facets=teeth%4==0?8:12;
   V hub=p.add(v(0,0,.038*scale)),back=p.add(v(0,0,-.038*scale));
   V prev=p.add(v(r,0,0).rotZ(angle));
   for(int i=1;i<=facets;i++){
    V edge=p.add(v((i%2==0?1:.76)*r,0,0).rotZ(angle+TAU*i/facets));
    int c=shade(color(brass,1),i%2==0?.83:1);
    g.quad(prev,back,edge,hub,c);
    prev=edge;
   }
   return;
  }
  arc(p,r*.83,.021*scale,PI/2,0,color(brass,1),teeth*2);
  for(int j=0;j<teeth;j++){
   double b=angle+j*TAU/teeth;
   V tip=p.add(v(r*cos(b),r*sin(b),0));
   g.box(tip,v(.026,.015,.036).mul(scale),v(0,0,b),color(brass,1));
   if(j%3==0)stroke(p,p.lerp(tip,.81),.013*scale,color(0xd3aa60,1));
  }
  orb(p,.034*scale,0xffde9a,1);
 }
 void dial(V p,double t,double scale){
  double r=.299*scale;
  g.sphere(p.add(v(0,0,-.049)),.061*scale,4,8,color(0xd1a856,1));
  arc(p,r,.018*scale,PI/2,0,color(0xf4d79c,1),36);
  String[] numbers={"XII","I","II","III","IV","V","VI","VII","VIII","IX","X","XI"};
  for(int i=0;i<12;i++){
   double a=-TAU*i/12;String number=numbers[i];
   stroke(p.add(v(0,r,0).rotZ(a)),p.add(v(0,r*.91,0).rotZ(a)),.008*scale,color(0xffedbf,1));
   if(low)continue;
   for(int j=0;j<number.length();j++){
    char mark=number.charAt(j);double x=(j-(number.length()-1)*.5)*.029;
    for(int s=-1;s<=1;s+=2){
     V start=v(x+(mark=='I'?0:s*.012),.26,0),end=v(x-(mark=='X'?s*.012:0),.205,0);
     stroke(p.add(start.rotZ(a).mul(scale)),p.add(end.rotZ(a).mul(scale)),.0045*scale,color(0xffedbf,1));if(mark=='I')break;
    }
   }
  }
  for(int i=0;i<2;i++)g.line(p,p.add(v(0,i==0?r*.56:r*.83,.014).rotZ(-t*TAU/(i==0?60:12))),.011*scale,color(0xffeabc,1));
 }
 void chrono(){
  double split=beat(2,2,4,10,14),rewind=beat(1,3,5,10,12);
  double u=clock,core=smooth(0,1.6,in)*(1-smooth(2.1,3.8,out)),body=smooth(1.1,3.4,in)*(1-smooth(.41,2.52,out));
  double shell=smooth(2.8,5,in)*(1-smooth(0,2,out));
  double cycle=cycle(u,12),flip=PI*smooth(11,12,cycle),sand=1-smooth(0,11,cycle);
  for(int side:new int[]{-1,1}){
   V p=v(0,.413*side,0).rotZ(flip).mul(core);
   arc(p,.215*core,.028*core,0,flip,color(0xe6b36b,1),24);
   if(!tiny)for(int j=0;j<8;j++){
    V edge=polar(j*PI/4,.205,.384*side).rotZ(flip).mul(core);
    stroke(edge,edge.mul(.08),.006,color(0xfff0cb,.61));
   }
   double fill=side>0?sand:1-sand;
   int panels=tiny?8:24;
   for(int j=0;j<panels;j++){
    V a=polar(j*TAU/panels,.205,.386*side),b=polar((j+1)*TAU/panels,.205,.386*side);
    g.quad(a.rotZ(flip).mul(core),b.rotZ(flip).mul(core),b.rotZ(flip).mul(.08*core),a.rotZ(flip).mul(.08*core),color(0xe2f5ff,.15+.13*cos(j*1.6)));
    if(j%(panels/4)==0)g.line(p,polar(j*TAU/panels,.214,.413*side).rotZ(flip).mul(core),.012,color(0xf4d79c,1));
   }
   int strata=tiny?2:low?5:15;
   if(fill>.001)for(int j=0;j<strata;j++){
    double h=1-fill*j/strata;V at=v(0,.375*h*side,0).rotZ(flip).mul(core);
    arc(at,.17*h*core,.018*core,0,flip,color(0xeac271,1),12);
   }
   for(int i=0;i<3;i++)g.line(polar(i*TAU/3,.234,0).rotZ(flip).mul(core),polar(i*TAU/3,.234,.403*side).rotZ(flip).mul(core),.015,color(0x987348,1));
  }
  for(int j=0;j<count(8,25,60);j++){
   double f=cycle(u*1.62+j*.177,1);
   V p=polar(j,.012+.066*f*f,-.36*f).rotZ(flip).lerp(randomVec(seed,j),1-body);
   light.spark(p,.015,color(0xffdb88,1-smooth(10,11,cycle)*body));
  }
  if(body>.001){
   for(int i=0;i<n(3,5,8);i++){
    double a=i*TAU/n(3,5,8)+.19,drive=u*.67+a+split*age;
    V p=v(.62,0,(i%2==0?-.27:.21)).rotZ(a).mul(body);
    V b=p.add(v((.36+.2*split)*body,0,0).rotZ(a));
    g.line(p,b,.024*body,color(0xa68356,1));
    gear(p,18,drive,body,0xd4a35b);gear(b,12,a-(drive-a)*1.5+PI/12,body,0xe8bc73);
   }
   for(int i=0;i<n(1,3,3);i++){
    double a=i*TAU/3;
    V p=v(0,.82,.53+split*.24).rotZ(a).mul(body);
    dial(p,u+(i==0?0:i==1?3:-3)*(1-split),body);
    if(rewind>0)for(int j=0;j<n(0,1,3);j++)arc(p.add(v(0,0,.095*(j+1)*rewind)),.299*body,.009,PI/2,(j+1)*.21*rewind,color(0xb4dce4,.48*rewind),28);
   }
   for(int i:new int[]{-1,1}){
    V p=v(i*.48,-.16,.13).mul(body),b=p.add(v(0,-.59*body,0).rotZ(.38*sin(2*u+i)));
    g.line(p,b,.013,color(0xffe0a1,1));orb(b,.082*body,0xf4d79c,1);
   }
  }
  if(shell>.001)for(int i=0;i<3;i++){
   double rx=1.15+i*.89+u*.098+split*i,rz=i*1.55+u*(.13+i*.02),r=(1.16+.108*i)*shell;
   arc(ZERO,r,.044*shell,rx,rz,color(0x987348,1),60);
   if(!tiny)arc(ZERO,r+.036*shell,.009*shell,rx,rz,color(0xffe3a7,1),60);
   for(int j=0;j<n(12,24,60);j+=tiny?3:1){
    double a=j*TAU/n(12,24,60)+u*.11;
    stroke(axis(polar(a,r-.048*shell,0),rx,rz),axis(polar(a,r-(j%5==0?.136:.08)*shell,0),rx,rz),.009,color(0xf4d79c,1));
   }
  }
 }
}

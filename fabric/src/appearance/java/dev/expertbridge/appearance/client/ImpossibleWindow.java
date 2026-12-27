package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;

/** Local projection within the existing 3 x 3 x 1.5 placement. */
final class ImpossibleWindow {
 final HoloArt art;
 final Mesh g,light;
 final double clock,opening,size,turn,recursion,split,shift;
 final boolean tiny,low;
 int face;
 double zoom=1,angle,depth;
 static final int IVORY=0xfff0e9db,GOLD=0xffffd990,AMETHYST=0xffaa97de,INK=0xff574783;
 ImpossibleWindow(HoloArt a){
  art=a;g=a.g;light=a.light;clock=a.clock;tiny=a.tiny;low=a.low;
  opening=smooth(.28,2.52,a.in)*(1-smooth(1.7,3.54,a.out));
  size=smooth(1.8,4.92,a.in)*(1-smooth(.06,2.36,a.out));
  turn=PI*a.beat(0,0,2.4,7,10);recursion=a.beat(1,0,6,9,12);split=a.beat(2,0,3,11,15);
  shift=smooth(1,5.5,HoloArt.cycle(clock,36)-30);
 }
 static V radial(double r,double angle,double z){return v(r*cos(angle),r*sin(angle),z);}
 V at(V p){return p.mul(zoom).rotZ(angle).add(v(0,0,depth)).rotY(face<0?PI:0);}
 void box(V p,double x,double y,double z,double roll,int col){
  g.box(at(p),v(x,y,z).mul(zoom),v(0,face<0?PI:0,face*(roll+angle)),col);
 }
 void bar(V a,V b,double width,int col){art.stroke(at(a),at(b),width*zoom,col);}
 void band(double r,double R,double z,double Z,int col,int steps){
  for(int j=0;j<steps;j++){
   double a=TAU*j/steps,b=TAU*(j+1)/steps;
   g.quad(at(radial(r,a,z)),at(radial(R,a,Z)),at(radial(R,b,Z)),at(radial(r,b,z)),col);
  }
 }
 void frame(){
  int n=tiny?16:low?32:64;
  zoom=opening;angle=0;depth=0;
  if(face==1)band(1.35,1.35,-.18,.18,INK,n);
  band(1.16,1.16,0,.24,0xff8671b0,n);
  band(1.16,1.21,.24,.29,GOLD,n);
  band(1.21,1.33,.29,.26,IVORY,n);
  if(!tiny)band(1.33,1.36,.26,.18,0xffb7a3d8,n);
  if(!low)band(1.245,1.264,.287,.284,0xffbd9855,n);
  for(int i=0;i<8;i++){
   double a=i*PI/4+PI/2;
   V base=radial(1.26,a,.295);
   boolean large=i%2==0;
   if(tiny)continue;
   box(base,large?.161:.092,large?.161:.092,.054,a+PI/4,GOLD);
   box(base.add(v(0,0,.061)),large?.126:.067,large?.126:.067,.034,a+PI/4,INK);
   V peak=at(base.add(v(0,0,.18)));
   for(int j=0;j<4;j++)g.triangle(peak,at(base.add(radial(large?.158:.09,a+j*PI/2,.095))),at(base.add(radial(large?.158:.09,a+(j+1)*PI/2,.095))),j%2==0?0xff9982d8:0xffe6ceff);
   if(!low)for(int j=1;j<=6;j++){
    double f=a+PI*j/28;
    box(radial(1.293,f,.285),.021,j==3?.042:.014,.007,f,0xffbf9152);
   }
  }
  // Indigo inner dome, light at the vanishing point. Two physically separate faces.
  for(int j=0;j<n;j++){
   double a=TAU*j/n,b=TAU*(j+1)/n;
   V c=at(v(0,-.12,.011));
   int edge=mix(0x1e1a45,0x574286,.44+.41*cos(a*3+clock*.12));
   art.ribbon(c,at(radial(1.174,a,.038)),at(radial(1.174,b,.038)),c,0xff77c0d0,0xff000000|edge,0xff000000|edge,0xff77c0d0);
  }
  if(tiny)return;
  band(1.111,1.119,.057,.057,0xffd5bb85,n);
  for(int i=0;i<art.n(0,10,25);i++){
   V p=at(radial(.34+.74*rand(art.seed,i,4),i*2.39+clock*.033,.09));
   light.spark(p,(.007+.011*rand(art.seed,i,2))*opening,color(0xc9f5ff,.72+.26*sin(i+clock*2)));
  }
 }
 void build(){
  g.studioLight();var a=art;double seam=sin(shift*PI);
  if(opening<1){
   double f=(1-opening)*smooth(0,.35,a.in)*(1-smooth(3.43,4,a.out));
   a.flare(ZERO,.24*f,0xe6e1ff,f);
   if(a.out<.01)a.stroke(v(.05,-f,0),v(-.05,f,0),.021,color(0x91faff,f));
   else g.box(ZERO,v(.16,.16,.16).mul(f),v(clock,clock*.7,0),AMETHYST);
  }
  if(opening<.001)return;
  int mode=(int)(HoloArt.cycle(clock,180)/36);
  for(int f:new int[]{1,-1}){
   if(tiny&&f*cos(a.view)<0){if(f==1){face=1;zoom=opening;band(1.35,1.35,-.18,.18,INK,16);}continue;}
   face=f;frame();if(size<.005)continue;
   int style=shift>.5?(mode+1)%5:mode;
   double span=size*(1-.91*seam);
   for(int j=0;j<=(low?0:4);j++){
    double nest=j==0?1:recursion*smooth(j*.17-.16,j*.17,recursion);
    if(nest<.01)break;
    zoom=span*nest*pow(.56,j);angle=turn+seam*PI*.54+split*.22+j*.21;
    depth=.105+.052*j;
    if(j==0)draw(style);
    else{depth=.475+j*.05;band(.88,1,0,0,GOLD,24);draw(1);}
   }
   if(split+seam>.01&&!low)for(int j=0;j<4;j++){
    V p=radial(.71,clock*.61+j*PI/2,.44);
    double r=.14*(split+seam);
    g.box(p,v(r,r,.044),v(.26,clock,j+clock*.4),AMETHYST);a.flare(p,r,0x9cebff,split+seam);
   }
  }
 }
 void draw(int style){
  switch(style){
   case 0->stairs();case 1->triangle();case 2->gravity();case 3->corridor();case 4->palace();
  }
 }
 void lamp(V p,double r){
  if(tiny)return;
  art.orb(at(p),r*zoom,0xffedb5,1);art.flare(at(p),r*2.44*zoom,0xffd86d,.96);
 }

 V step(double f){
  double progress=4*f,local=progress-floor(progress);int i=(int)progress%4;
  V a=radial(.84,PI*.5*i,.24),b=radial(.84,PI*.5*(i+1),.24);
  return a.lerp(b,local).add(v(0,.042*sin(local*TAU),.106*sin(local*TAU)));
 }
 void stairs(){
  int n=tiny?16:low?24:40;
  for(int j=0;j<n;j++){
   double f=(j+.5)/n;V p=step(f).mul(1+.16*split);
   box(p,.098*40/n,.081*40/n,.105,0,j<n/2?IVORY:AMETHYST);
   if(!low)box(p.add(v(0,.074,.092)),.098,.009,.021,0,GOLD);
   if(j%(n/4)==0&&!tiny){
    V start=step(j/(double)n);
    box(start,.134,.17,.158,0,INK);box(start.add(v(0,.123,.021)),.15,.048,.161,0,GOLD);
    box(start.add(v(0,-.08,.182)),.053,.053,.045,PI/4,AMETHYST);
   }
  }
  for(int i=0;i<art.n(1,2,3);i++)lamp(step(HoloArt.cycle(clock*.107+i/3.,1)).add(v(0,.121,.156)),.047);
 }
 void triangle(){
  // Three mitred rails. At each corner the high edge of one rail
  // becomes the inner bevel of the next. All six ends have caps.
  for(int i=0;i<3;i++){
   double a=PI/2+i*TAU/3,b=a+TAU/3;
   V offset=radial(.13*split,a+PI/3,0);
   int tone=new int[]{IVORY,0xffc6b0ef,0xffe6dcff}[i];
   V l=radial(1.014,a,.215).add(offset),r=radial(1.014,b,.376).add(offset);
   V u=radial(.72,a,.241).add(offset),v=radial(.72,b,.402).add(offset);
   V x=radial(.49,a,.16).add(offset),y=radial(.49,b,.321).add(offset);
   V d=v(0,0,-.105);
   g.quad(at(l),at(r),at(v),at(u),tone);
   g.quad(at(u),at(v),at(y),at(x),i==1?0xff997ac7:0xffad9bcf);
   g.quad(at(l),at(l.add(d)),at(r.add(d)),at(r),INK);
   g.quad(at(x),at(y),at(y.add(d)),at(x.add(d)),INK);
   g.quad(at(l),at(u),at(u.add(d)),at(l.add(d)),GOLD);
   g.quad(at(u),at(x),at(x.add(d)),at(u.add(d)),AMETHYST);
   g.quad(at(r),at(r.add(d)),at(v.add(d)),at(v),AMETHYST);
   g.quad(at(v),at(v.add(d)),at(y.add(d)),at(y),GOLD);
   if(split<.9){
    V join=radial(.13*split,b+PI/3,0).sub(offset).add(v(0,0,-.161));
    g.quad(at(r),at(v),at(v.add(join)),at(r.add(join)),AMETHYST);
    g.quad(at(v),at(y),at(y.add(join)),at(v.add(join)),INK);
   }
   if(!tiny){
    bar(u,v,.011,GOLD);bar(l,r,.007,IVORY);
    lamp(l.lerp(u,.6).lerp(r.lerp(v,.6),HoloArt.cycle(clock*.21,1)).add(v(0,0,.038)),.042);
   }
  }
 }
 void arch(V p,double r,double h,int col){
  int steps=tiny?5:low?9:16;
  for(int side:new int[]{-1,1}){
   V base=p.add(v(side*r,0,0));
   box(base.add(v(0,h*.5,0)),r*.122,h*.5,r*.113,0,col);
   if(!tiny)box(base.add(v(0,h,0)),r*.176,r*.065,r*.146,0,color(GOLD,(col>>>24)/255.));
  }
  V center=p.add(v(0,h,0));
  for(int j=0;j<steps;j++){
   double a=PI*j/steps,b=PI*(j+1)/steps;
   V x=center.add(radial(r*.864,a,0)),y=center.add(radial(r*.864,b,0));
   V s=center.add(radial(r*1.128,a,0)),t=center.add(radial(r*1.128,b,0));
   g.quad(at(x),at(y),at(t),at(s),j==steps/2?color(GOLD,(col>>>24)/255.):col);
   if(!tiny)g.quad(at(x),at(y),at(y.sub(v(0,0,.06*r))),at(x.sub(v(0,0,.06*r))),color(INK,(col>>>24)/255.));
  }
 }
 void gravity(){
  double base=angle;
  for(int i=0;i<3;i++){
   angle=base+i*TAU/3+.15*sin(clock*.46+i)+clock*.082;
   double z=.15+i*.073;
   int stone=i==0?IVORY:AMETHYST;
   arch(v(-.16,-.79,z),.189,.266,stone);
   int n=tiny?5:10;
   for(int j=0;j<n;j++){
    double a=(j+.5)/n-.5;
    V q=radial(.82,a*1.47-PI/2,z);
    box(q,.61/n,.045,.084,a*1.47,stone);
    if(!low)box(q.add(v(0,0,.089)),.6/n,.012,.009,a*1.47,GOLD);
   }
   for(int j=0;j<(tiny?3:6);j++)box(v(.41-j*.058,-.63+j*.081,z+.104),.059,.044,.041,0,IVORY);
   double u=.5+.5*sin(clock*1.17+i*2);
   lamp(v(.41-.31*u,-.51+.42*u,z+.17),.048);
  }
  angle=base;
  lamp(v(0,0,.4),.07);
 }
 void corridor(){
  int n=tiny?2:low?3:5;
  double travel=clock*.26;
  for(int j=0;j<=n;j++){
   double f=(j+HoloArt.cycle(travel,1))/(n+1);
   double r=pow(.1,f),z=.48*(1-f);
   double vis=smooth(0,.119,f)*(1-smooth(.81,1,f));
   if(vis<.01)continue;
   V p=v(.111*sin(clock*.4+f*2)*(1-r),-.63*r,z);
   int tone=(((int)floor(travel)-j)&1)==0?IVORY:AMETHYST;
   arch(p,.61*r,.82*r,color(tone,vis));
   box(p,.78*r,.053*r,.054*r,0,color(GOLD,vis));
   if(!tiny)for(int side:new int[]{-1,1}){
    V last=p.add(v(side*.49*r,0,0));
    bar(last,v(0,0,.012),.009,color(GOLD,vis));
    lamp(last.add(v(0,.15*r,0)),.053*r*vis);
   }
  }
 }
 void palace(){
  double base=angle;
  for(int i=-1;i<=1;i++){
   double drift=(.5+.5*sin(clock*.54))*split+.14*sin(clock*.67)*i;
   angle=base+drift;
   V at=v(i*(.48+.18*split),-.39-.26*abs(i)+.09*sin(clock*.7+i),.19+.08*i);
   box(at,.29,.066,.115,0,INK);
   box(at.add(v(0,.067,0)),.31,.026,.13,0,GOLD);
   arch(at.add(v(0,.09,0)),.2,i==0?.58:.31,i==0?IVORY:AMETHYST);
   V cap=at.add(v(0,i==0?.99:.72,0));
   box(cap,.26,.044,.08,0,IVORY);
   box(cap.add(v(0,.138,0)),.112,.112,.091,PI/4,GOLD);
   if(!tiny)lamp(cap.add(v(0,.262,.064)),.047);
  }
  angle=base;
  for(int j=0;j<6;j++)box(v(0,-.44-.069*j,.29+.047*j),.18+.023*j,.039,.037,0,j%2==0?IVORY:AMETHYST);
 }
}

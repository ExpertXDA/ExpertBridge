package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.Accessories.Mood.*;
import static java.lang.Math.*;

/** A strip returns behind itself around each hollow ear. The rows always
 * follow the warp of the cloth, so the highlight stays on the pleat. */
final class SatinKnot {
 final AccessoryArt a;
 final AccessoryArt.Pose p;
 final Mesh g;
 final V center;
 final int dye,shadow,pearl;
 final double t,scale,joy,bounce,heart,snarl,cute,tie,loops,unwind;
 SatinKnot(AccessoryArt art){
  a=art;g=a.g;p=a.p;t=a.t;
  dye=AccessoryArt.SATIN[p.gear.bow()];
  shadow=mix(dye,0x350e36,.47);pearl=mix(dye,0xfffcf4,.76);
  double s=p.sceneAge;
  cute=p.clip(1);snarl=p.clip(3);heart=p.clip(4);
  joy=p.clip(2)+a.pulse()+p.accent*.47;
  bounce=.44*p.land+.68*joy*sin(t*9)+.32*sin(p.step)*p.run+.48*sin(t*15)*(p.hurt+p.feel(FEAR)+p.feel(PANIC))+.37*snarl*sin(s*14);
  scale=(1+(.25*smooth(1,2.5,s)*(1-smooth(4.5,6,s))-.16*(1-smooth(.86,1.8,s)))*cute)*(1-.19*a.fold);
  center=v(.026*bounce,-.31+.084*bounce+.02*sin(t*2)+.066*p.jump,a.back+.196+.13*p.fly);
  tie=smooth(.08,.38,a.enter)*(1-smooth(.62,.95,a.leave));
  loops=smooth(.22,.82,a.enter)*(1-smooth(.13,.76,a.leave));
  unwind=smooth(.36,.98,a.enter)*(1-smooth(.03,.61,a.leave));
 }
 void draw(){
  int n=a.n(0,8,16);
  if(tie>.004)knot();
  for(int side=-1;side<=1;side+=2){
   if(loops>.004)loop(side);
   tails(side);
  }
  g.compact=true;
  double magic=smooth(2,2.8,p.sceneAge)*(1-smooth(4.45,5.62,p.sceneAge))*cute;
  for(int i=0;i<n&&magic>.01;i++){
   double u=(i*.618+t*.53)%1;
   V pt=center.add(v(.85*sin(i*7)+.13*sin(u*6+i),u*1.3-.45,.45+.25*cos(i)));
   if(i%2==0)AccessoryArt.heart(g,pt,.078,0xff70ad,sin(PI*u)*magic);
   else a.star(pt,.072,0xffdf83,magic*sin(PI*u));
  }
 }
 void knot(){
  int rings=a.n(5,9,13),sides=a.n(8,12,16);
  V[] last=null;
  for(int i=0;i<=rings;i++){
   double x=2.*i/rings-1,bulge=.79+.24*sqrt(1-x*x)+.035*cos(8*x);
   V[] strip=new V[sides+1];
   for(int j=0;j<=sides;j++){
    double u=j*2*PI/sides;
    strip[j]=center.add(v(.134*x,(.168-.012*bounce)*bulge*sin(u),.176*bulge*cos(u)+.095)
       .rotZ(.13+.06*bounce).mul(tie*scale));
    if(i>0&&j>0){
     int c=i==1||i==rings?pearl:mix(shadow,pearl,.36+.25*sin(u)+.32*pow(cos(6*x+sin(u)),6));
     g.quad(last[j-1],strip[j-1],strip[j],last[j],color(c,tie));
    }
   }
   last=strip;
  }
  V stone=center.add(v(0,.01,.267).mul(tie*scale));
  g.sphere(stone,.078*tie*scale,4,8,color(0xe4ac61,tie),.56);
  g.sphere(stone.add(v(0,0,.033*tie*scale)),.062*tie*scale,5,8,color(pearl,tie),.61);
 }
 int shade(double u,double y,double pleat,double alpha,int side){
  double light=pow(max(0,cos(u*6.28+.58*pleat+.34*y+.46*p.view+.15*sin(t*.71+side))),6);
  int c=mix(shadow,dye,.46+.38*pleat+.11*y);
  c=mix(c,pearl,.71*light+.14*max(0,pleat));
  if(p.pair(3))c=mix(c,AccessoryArt.hue(t*1.6+u*4+y*.71),.12+.11*light);
  return color(c,alpha);
 }
 void span(V[] prev,V[] row,int[] old,int[] current,double opacity){
  int end=row.length-1;
  for(int j=1;j<=end;j++)a.ribbon(prev[j-1],row[j-1],row[j],prev[j],old[j-1],current[j-1],current[j],old[j]);
  if(!a.low){
   a.stroke(prev[0],row[0],.009*scale,color(pearl,opacity));
   a.stroke(prev[end],row[end],.009*scale,color(pearl,opacity));
  }
 }
 void loop(int side){
  int steps=a.n(12,24,32),lanes=a.n(4,8,12);
  double tilt=.17+.12*bounce+.058*sin(t*2.35+side)+side*.17*(p.feel(CONFUSION)+p.feel(CURIOSITY))-.2*(p.feel(SADNESS)+p.feel(TIREDNESS))-.31*p.feel(EMBARRASSMENT);
  V[] prev=null;int[] old=null;
  for(int i=0;i<=steps;i++){
   double theta=i*2*PI/steps,f=.5-.5*cos(theta);
   V[] row=new V[lanes+1];int[] col=new int[lanes+1];
   for(int j=0;j<=lanes;j++){
    double y=j*2./lanes-1;
    double crease=cos(y*7.9+theta*.62+.31*sin(t+side))*sin(PI*f*.84+.42);
    double x=.064+(.772+.067*y-.083*y*y)*f;
    double z=.19*sin(theta)*(.62+.62*f)+.054*crease+.054*y*y+.061*f*(p.run-.55*side*p.turn);
    double h=(.088+.304*pow(f,.68))*y+.046*f+.033*sin(theta*1.5)*sin(PI*f);
    row[j]=center.add(v(side*x,h,z).rotZ(side*tilt).rotY(-side*a.fold*.87).mul(loops*scale));
    col[j]=shade(f*.89-.26,y,crease,loops,side);
   }
   if(prev!=null)span(prev,row,old,col,loops);
   prev=row;old=col;
  }
 }
 void tails(int side){
  int steps=a.n(6,12,16),lanes=a.n(4,6,8);
  double opacity=smooth(0,.18,a.enter)*(1-smooth(.79,1,a.leave));
  double fly=cute*smooth(.9,2.52,p.sceneAge)*(1-smooth(4.5,5.88,p.sceneAge));
  V at=center;V[] prev=null;int[] old=null;
  for(int i=0;i<=steps;i++){
   double u=(double)i/steps,lag=t-.312*u;
   double air=sin(3*lag-4.1*u+.9*side);
   double x=.215+.61*exp(-5*u)+.18*air+.41*fly+((p.gear.bits()&4)!=0?.32*(1-u):0);
   double y=-1+.91*p.fall+.38*p.fly+.2*sin(p.step-3*u)*p.run+.29*p.land+.38*p.swim+1.23*fly;
   double z=.27+.21*air+.32*u*p.turn*side+.24*joy*sin(lag*8)+1.4*p.run+.18*p.wind-.28*p.stop;
   V dir=v(side*x,y,max(-.08,z)*p.rear).norm();
   if(i>0)at=at.add(dir.mul(1.29*scale/steps));
   V pos=at;
   if(snarl>0){
    V knot=center.add(v(side*.15*sin(10*u),-u,.25*u+side*.13*cos(10*u)*smooth(0,.2,u)));
    pos=pos.lerp(knot,snarl);
   }
   if(heart>0){
    V beat=center.add(v(side*.554*pow(sin(PI*u),3),.4*cos(PI*u)-.168*cos(2*PI*u)-.063*cos(3*PI*u)-.041*cos(4*PI*u)-.128,.33*smooth(0,.35,u)));
    pos=pos.lerp(beat,heart);
   }
   V loose=center.add(v(side*1.25*u,.086*sin(5*u+t*3),.14*sin(u*PI)));
   pos=loose.lerp(pos,unwind);
   double angle=atan2(dir.x(),-dir.y());
   V wide=v(side,0,0).rotY(.46*sin(lag*3+u*5)+.28*p.turn).rotZ(angle);
   wide=wide.lerp(v(side*cos(PI*u),sin(PI*u),0),heart).lerp(v(0,1,0),1-unwind).mul((.089+.043*u)*scale);
   V[] row=new V[lanes+1];int[] col=new int[lanes+1];
   for(int j=0;j<=lanes;j++){
    double w=j*2./lanes-1,crease=cos(4.3*w+u*5+.68*air);
    double notch=.162*(1-abs(w))*smooth(.78,1,u);
    row[j]=pos.add(wide.mul(w)).add(v(0,0,.024*crease)).sub(dir.mul(notch));
    col[j]=shade(u+.31,w,crease,opacity,side);
   }
   if(prev!=null)span(prev,row,old,col,opacity);
   if(i==steps&&!a.low)for(int j=1;j<=lanes;j++)a.stroke(row[j-1],row[j],.009,color(pearl,opacity));
   if(p.pair(2)&&i==steps/2){
    for(int wing:new int[]{-1,1})a.quill(g,pos,pos.add(v(.082*wing,.067*sin(t*13),.074)),v(0,.056,0),v(.012,0,0),0xffdfa0,0xffaeca,opacity);
   }
   prev=row;old=col;
  }
 }
}

package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;
import java.util.*;

final class AbyssalReach {
 private static final int BLACK=0x06050a, BODY=0x17141e, RIDGE=0x403a48, GLINT=0xf4f2ff;
 private final AccessoryArt a;
 private final AccessoryArt.Pose p;
 private final Mesh g;
 private final V heart;
 private final double t,extra,knot,grasp,hug;
 AbyssalReach(AccessoryArt b){
  a=b;p=b.p;t=b.t;g=b.g;
  double s=p.sceneAge;
  extra=p.clip(1)*smooth(1.5,3,s)*(1-smooth(5.5,7,s));
  knot=p.clip(2);grasp=p.clip(3);hug=p.clip(4);
  heart=v(0,-.32,b.back+.093);
 }
 void draw(){
  double pulse=(p.pair(2)?p.beat:sin(t*3))*(1+p.clip(1)*2);
  double core=(.153+.012*pulse)*a.amount;
  ball(heart,core,BLACK,a.amount);
  if(!a.tiny)for(int j=0;j<6;j++){
   var v=heart.add(v(.107*cos(j*PI/3),.119*sin(j*PI/3),.058+.022*cos(t*3-j)).mul(a.amount));
   ball(v,core*(.41+.09*sin(t*4+j)),j%2==0?BODY:BLACK,a.amount);
  }
  for(int i=0;i<(extra>.002?8:4);i++)limb(i);
  if(!a.low)for(int i=0;i<a.n(0,12,16);i++){
   double u=(t*.36+i*.619)%1,spread=.32+.67*u;
   V source=heart.add(v((i%2==0?1:-1)*spread,.52*cos(i*2.7)+.27*sin(u*PI),.19+.13*cos(i*5)));
   V target=source.add(v(.06*sin(u*7+i),-.61*u*u,.11*u));
   V drop=source.lerp(heart,smooth(.05,.61,a.enter)).lerp(target,smooth(.61,1,a.enter)*(1-a.leave));
   ball(drop,(.022+.015*cos(i*3.1))*sin(PI*u),BODY,a.leave>0?1-a.leave:1);
  }
  g.compact=true;
 }
 void ball(V center,double radius,int rgb,double opacity){
  if(radius>.002)g.sphere(center,radius,a.low?3:4,a.low?4:7,color(rgb,opacity),.51);
 }
 void limb(int i){
  int side=i%2==0?1:-1;
  boolean top=(i&2)==0,echo=i>=4;
  double weight=echo?extra:1;
  double grow=smooth(.08+i%4*.074,.75+i%4*.074,a.enter)*(1-smooth(0,.84,a.leave))*weight;
  if(grow<.005)return;
  double phase=t*(.96+.047*i)+i*2.39;
  double want=max(max(p.attack,grasp*(i==0?1:0)),max(p.pair(0)&&i==0?.97:0,pow(max(0,cos(phase*.55)),10)));
  double fingers=want*grow;
  double reach=(top?1.77:1.425)*grow*(1-.46*a.fold)*(1-.105*want);
  int steps=a.tiny?8:a.n(12,24,32);
  V[] points=new V[steps+1];double[] width=new double[steps+1];
  V cursor=heart;
  for(int j=0;j<=steps;j++){
   double u=j/(double)steps;
   double ripple=phase-u*5.7;
   double arc=(top?1:-1)*(.36+.83*cos(4.5*u-.31)+.97*smooth(.67,1,u));
   arc+=.64*sin(ripple)+.23*sin(1.62*phase-u*8)+.22*p.jump+.48*p.fall-.45*p.land-.62*p.fly;
   arc+=p.swim*.4*sin(t*4-u*6)+.19*p.hurt*sin(t*14-j*.17);
   double curl=sin(phase*.58)*1.24*smooth(.62,1,u);
   double rake=.34+.24*cos(ripple*.84)+.61*p.run+.18*p.stop+.34*side*p.turn*u;
   if(echo){arc+=(top?-.65:.57);rake+=.47;}
   arc+=curl+(top?.18:-.14);
   // Eight separate paths. The near pair sweeps low, the outer pair breaks the horizon.
   double fan=(top?1:-1)*(echo?.208:1.04);
   fan+=.39*sin(u*6.4+.42*sin(phase))+.17*sin(phase-u*4)+.44*sin(phase)*smooth(.69,1,u);
   arc+=(fan-arc)*extra;
   rake+=((echo?.23:.53)+.14*cos(phase+u*4)-rake)*extra;
   V tangent=v(side*cos(arc)*cos(rake)*p.room,min(p.ceiling,sin(arc)),sin(rake)*p.rear).norm();
   if(j>0)cursor=cursor.add(tangent.mul(reach/steps));
   V pt=cursor;
   if(top&&knot>.001){
    double a=10.4*u+phase*.21;
    V braid=heart.add(v(side*.21*sin(a)*smooth(0,.27,u),1.22*u,.46*u+side*.196*cos(a)*smooth(0,.26,u)));
    pt=pt.lerp(braid,knot);
   }
   if(hug>0){
    V clasp=heart.add(v(side*.485*sin(PI*u*.91),top?.21*u:-.31*u,-.83*smooth(.11,.92,u)));
    pt=pt.lerp(clasp,hug);
   }
   if(p.pair(0)&&i==0)pt=pt.lerp(heart.add(v(.82*u,.45*u+.27*sin(u*PI),.44*u)),.68+.32*a.swirl);
   if(p.pair(1))pt=pt.lerp(heart.add(AccessoryArt.circle(i*PI/2+t*.32,.94*u,.5*sin(PI*u)-.74*u)),.53*a.swirl);
   if(p.pair(2))pt=pt.lerp(heart.add(v(p.wind*u,.23*sin(phase+u*3),.89*u)),.52*u);
   points[j]=pt;
   double bulb=.029*exp(-pow((u-.61-.069*sin(phase))/.128,2));
   width[j]=(.006+.106*pow(1-u,1.52)+bulb+.008*sin(u*PI)*sin(2*ripple+u*4)+.078*want*smooth(.72,.95,u))
      *grow*(1+.1*p.fall)*(echo?.67:1)*(p.pair(2)?1+.14*p.beat:1);
  }
  V tip=points[steps],axis=tip.sub(points[steps-1]).norm();
  if(i==0&&p.pair(0))a.palm=tip;
  V lateral=skin(points,width,grow,phase);
  if(fingers>.025)claw(tip,axis,lateral,fingers,phase);
  if(p.pair(1)&&!a.tiny){
   double f=(t*.57+.25*i)%1;
   ball(tip.lerp(AccessoryArt.circle(i*PI/2+t*.3,.82,-1.34),f),.055*sin(PI*f),RIDGE,grow);
  }
 }
 V skin(V[] path,double[] radii,double grow,double phase){
  int sides=a.tiny?4:a.n(5,7,9);V prev=null;V[] lane=null;
  for(int j=0;j<path.length;j++){
   V dir=path[min(j+1,path.length-1)].sub(path[max(j-1,0)]).norm();
   V n=prev==null?dir.cross(v(0,0,1)):prev.sub(dir.mul(prev.dot(dir)));
   if(n.len()<.0001)n=dir.cross(v(0,1,0));
   prev=n.norm();V bin=dir.cross(prev);
   V[] ring=new V[sides];
   double u=j/(double)(path.length-1);
   for(int k=0;k<sides;k++){
    double angle=2*PI*k/sides+.35*sin(phase-u*6);
    V outer=prev.mul(cos(angle)).add(bin.mul(sin(angle)*.85));
    ring[k]=path[j].add(outer.mul(radii[j]*(1+.085*sin(3*angle+phase-u*12))));
   }
   if(lane!=null)for(int k=0;k<sides;k++){
    int next=(k+1)%sides;
    int rgb=k==0||k==sides/2?mix(BODY,RIDGE,.84):k%3==0?BODY:BLACK;
    double pulse=pow(max(0,cos(phase*1.61-u*12)),13);
    if(k==0||k==sides/2)rgb=mix(rgb,GLINT,.64*pulse);
    g.quad(lane[k],lane[next],ring[next],ring[k],color(rgb,grow));
   }
   lane=ring;
  }
  return prev;
 }
 void claw(V tip,V dir,V right,double f,double phase){
  V up=dir.cross(right);
  ball(tip,.073*f,BODY,1);
  for(int k=0;k<3;k++){
   double angle=k*2*PI/3+.53*sin(phase)+.47*grasp;
   V side=right.mul(cos(angle)).add(up.mul(sin(angle)));
   double flex=.128+.042*sin(t*4.3+k*2.1);
   V b=tip.add(dir.mul(.109*f)).add(side.mul(.128*f));
   V c=b.add(dir.mul(.126*f)).add(side.mul(.037*f));
   V d=c.add(dir.mul(.079*f)).sub(side.mul(flex*f));
   g.tube(List.of(tip,b,c,d),new double[]{.045*f,.036*f,.024*f,.002},a.low?4:6,color(BLACK,1));
   if(!a.low)a.quill(g,c,d,dir.cross(side).mul(.018*f),side.mul(.023*f),0xb9b5cb,GLINT,1);
  }
 }
}

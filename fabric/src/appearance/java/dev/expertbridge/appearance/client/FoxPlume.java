package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.Accessories.Mood.*;
import static java.lang.Math.*;

final class FoxPlume {
 private static final int[][] DYES={{0xf4f2f8,0xb6a5d8,0x645784,0xfffcff},{0xeb823c,0xa83c21,0x50212a,0xfff0d8},{0x49405f,0x262239,0x121426,0xf6e6ff}};
 private static final double[] PROFILE={.069,.092,.136,.172,.204,.221,.209,.179,.119,.06,.003};
 private final AccessoryArt a;
 private final AccessoryArt.Pose p;
 private final double t,joy,alarm,drowsy,listen,anger;
 private final int fur,shade,dark,white;
 FoxPlume(AccessoryArt art){
  a=art;p=art.p;t=a.t;
  int[] colors=DYES[p.gear.fox()];fur=colors[0];shade=colors[1];dark=colors[2];white=colors[3];
  joy=min(1,a.pulse()+p.pet+.45*p.accent+.62*sin(a.enter*PI));
  alarm=max(p.feel(PANIC),p.feel(FEAR));
  drowsy=min(1,p.sleep+p.clip(4)+.76*p.feel(TIREDNESS)+.38*p.feel(SADNESS));
  listen=min(1,p.clip(2)+p.feel(CURIOSITY)+p.feel(CONFUSION));
  anger=p.feel(ANGER)+p.feel(DISPLEASURE);
 }
 void draw(){
  if((p.parts&2)!=0){ear(-1);ear(1);a.head.compact=true;}
  if((p.parts&4)!=0){tail();a.g.compact=true;}
 }
 private void ear(int side){
  double born=smooth(side<0?.02:.145,side<0?.58:.695,a.enter);
  double size=born*(1-smooth(.16,.97,a.leave));
  if(size<.004)return;
  double pin=clamp(.24*p.run+.56*p.sneak+.82*p.swim+.79*p.fly+.91*drowsy+.67*alarm+.39*anger+.76*p.hurt+.51*p.feel(EMBARRASSMENT)+a.leave,0,1);
  double flutter=.19*pow(max(0,cos(t*1.78+side*1.52)),8)*sin(t*16+side);
  double yaw=side*.19+listen*(side<0?-.76:.11)+.16*p.turn+flutter;
  double shake=(joy*.14+.23*sin(PI*born))*sin(t*11+side*.8);
  double lean=.18+pin*.58+shake+.12*listen*side+.15*anger+flutter;
  V root=v(side*.139,.465+p.helmet,.008);
  V[] prev=null;
  for(int j=0;j<=3;j++){
   double u=j/3.,bend=lean+.13*u+.058*sin(t*3-1.6*u+side);
   V axis=v(side*sin(bend),cos(bend),0).rotX(.07+pin*1.14-.21*p.jump-.1*listen).rotY(yaw);
   V wide=v(side*cos(bend),-sin(bend),0).rotX(.07+pin*1.14-.21*p.jump-.1*listen).rotY(yaw);
   V forward=axis.cross(wide).mul(side);
   if(j>0)root=root.add(axis.mul((.122-.005*j)*size*p.ceiling));
   double r=(j==0?.113:j==1?.107:j==2?.073:.008)*size;
   V[] ring={root.sub(wide.mul(r)),root.sub(wide.mul(r*.68)).add(forward.mul(.3*r)),root.add(forward.mul(.2*r)),root.add(wide.mul(.68*r)).add(forward.mul(.3*r)),root.add(wide.mul(r)),root.sub(forward.mul(.79*r))};
   if(prev!=null)for(int i=0;i<6;i++){
    int next=(i+1)%6;
    int rgb=(i==1||i==2)?(j==3?shade:i==1?0xfab5c5:0xcc7795):j==3?dark:i==4?shade:fur;
    a.head.quad(prev[i],prev[next],ring[next],ring[i],color(rgb,size));
   }
   if(!a.low&&j==1){
    V at=ring[0];
    a.quill(a.head,at.sub(axis.mul(.051*size)),at.add(axis.mul(.095*size)).sub(wide.mul(.049*size)),wide.mul(.035*size),forward.mul(.029*size),white,shade,size);
   }
   if(j==3&&a.leave>0)a.particle(root.add(v(side*.08,a.leave*.1,0)),.019,white,sin(a.leave*PI));
   prev=ring;
  }
 }
 private void tail(){
  double size=a.amount;
  if(size<.001)return;
  double wrap=clamp(drowsy+.49*p.feel(EMBARRASSMENT)+.42*p.sneak+.45*(1-p.rear),0,1);
  double glide=max(p.fly,p.swim),signal=sin(t*9.1)*p.feel(AWKWARDNESS);
  V at=v(0,-.629,a.back-.032);
  V[] prev=null;V axis=v(1,0,0);
  int sides=a.tiny?5:a.low?7:10;
  double length=(1.169-.28*(1-p.rear)-.09*p.sneak)*size;
  for(int j=0;j<=10;j++){
   double u=j*.1,lag=t-.035*j;
   double swish=.57*sin(1.84*lag-.84*u)+.18*sin(3.2*lag-.63*u);
   swish+=.23*p.run*sin(.79*p.step-2.4*u)+.67*joy*sin(7.5*lag-.48*u)+.17*signal;
   swish+=.3*listen+.28*p.hurt*sin(9*lag)+.23*anger*sin(7*lag)+.37*sin(2*PI*a.leave);
   double yaw=.16+(.34+u*.96)*swish+.56*p.turn*u+.23*p.stop*sin(lag*4);
   double pitch=-.57+.89*u+.29*sin(PI*(u-.57))+.14*cos(lag*2.3)+.25*p.run+.34*joy+.65*alarm+.34*p.fall-.2*p.land-.34*p.jump;
   pitch-=glide*(.84+.3*u);yaw=yaw*(1-.74*glide)+p.swim*.25*sin(5*t-6*u);
   yaw+=(1-a.enter)*u*1.28;
   // Curl in angle space. The tangent never passes through a zero vector.
   yaw+=(.86+3.01*u-yaw)*wrap;
   pitch+=(-.83+.8*u-pitch)*wrap;pitch=clamp(pitch,-1.34,1.27);
   V dir=v(sin(yaw)*cos(pitch),sin(pitch),cos(yaw)*cos(pitch));
   if(j>0)at=at.add(dir.mul(length*.1));
   axis=axis.sub(dir.mul(axis.dot(dir))).norm();
   V up=dir.cross(axis).norm();
   double radius=PROFILE[j]*size*(1+.18*p.fall-.17*wrap);
   V[] ring=new V[sides];
   for(int i=0;i<sides;i++){
    double angle=i*2*PI/sides+.34*u+.12*u*sin(lag*2.5);
    V norm=axis.mul(cos(angle)).add(up.mul(sin(angle)*1.08));
    double jag=j==7?cos(i*PI)*.028*size:0;
    ring[i]=at.add(norm.mul(radius)).add(dir.mul(jag));
    if(!a.low&&(j==3||j==5)&&i%2==(j/2)%2){
     V base=at.add(norm.mul(radius*.88));
     V tip=base.add(dir.mul(.136*size)).add(norm.mul(.044*size));
     V span=dir.cross(norm).mul(.051*size);
     a.quill(a.g,base,tip,span,norm.mul(.029*size),fur,mix(fur,shade,.7),size);
    }
   }
   if(prev!=null)for(int i=0;i<sides;i++){
    int k=(i+1)%sides;
    double light=.5+.5*sin((i+.5)*2*PI/sides);
    int base=j>7?mix(white,0xa6a0c4,.44):j==7?mix(fur,shade,.36):j==1?shade:fur;
    int c=mix(base,j>7?white:shade,j>7?light:.08+.52*(1-light));
    a.g.quad(prev[i],prev[k],ring[k],ring[i],color(c,size));
   }
   if(a.leave>0&&j%3==2)a.particle(at.add(up.mul(.17*a.leave)),.018,white,sin(PI*a.leave));
   prev=ring;
  }
  if(p.pair(1)){
   double time=t%6;
   V petal=at.add(v(.16*sin(4*time),.13+.19*max(0,time-3),.06*max(0,time-3)));
   a.quill(a.g,petal,petal.add(v(.096,.036,0)),v(0,.042,.01),v(0,0,.016),0xffaed9,0xc75590,size*smooth(0,1,time)*(1-smooth(4,6,time)));
  }
 }
}

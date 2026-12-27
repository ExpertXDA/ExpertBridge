package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;

/** Six fans. Each shard has its own keel, two bevelled faces and a free tip. */
final class SeraphMantle {
 private static final int IVORY=0xf4f0e8, SILVER=0xd5dceb, GOLD=0xd5bb85, INK=0x7971a6, ICE=0xc4dfff;
 // Shoulder and tip of each pinion in the wing's coronal plane, in blocks.
 private static final double[][][] FAN={
  {{.25,-.11,.53,1.02},{.39,.025,.92,1.12},{.63,.19,1.25,1.01},{.86,.31,1.52,.83}},
  {{.275,-.32,1.03,.18},{.52,-.30,1.42,.23},{.77,-.27,1.62,.02},{.96,-.24,1.51,-.34}},
  {{.27,-.54,.46,-1.25},{.42,-.57,.79,-1.16},{.63,-.58,1.10,-1.01},{.85,-.54,1.32,-.78}}
 };
 private static final int[] SIDES={-1,1};
 private final AccessoryArt brush;
 private final AccessoryArt.Pose p;
 private final Mesh shell,glow;
 private final double t,flight,fold;
 SeraphMantle(AccessoryArt b){
  brush=b;p=b.p;shell=b.g;glow=b.light;
  t=p.pair(1)?AuraArt.localTime(b.t,p.wind):b.t;
  flight=p.fly;fold=clamp(b.fold+.24*p.swim,0,1);
 }
 void draw(){
  for(int side:SIDES)for(int tier=0;tier<3;tier++)fan(side,tier);
  if(!brush.low)for(int i=0;i<brush.n(0,12,16);i++){
   double a=(i*.618+t*.26)%1;
   var pos=v((i%2==0?1:-1)*(.31+.95*(1-fold*.62)*abs(sin(i*1.52))+.08*sin(4*a+i)),.66*cos(i*4)-.91*a,brush.back+.24+.09*sin(i));
   brush.particle(pos,.012+.008*a,i%3==0?ICE:GOLD,brush.amount*sin(PI*a)*.75);
  }
  shell.compact=true;
 }
 private void fan(int side,int tier){
  double s=p.sceneAge,swap=p.clip(1)*(1-fold),lag=.32*tier;
  V last=null;
  for(int j=0;j<4;j++){
   var plan=FAN[tier][j];double u=j/3.,phase=t-.085*j-lag;
   double seed=.09*tier+.125*j;
   double birth=smooth(.03+seed,.39+seed,brush.enter);
   double lost=smooth(.04+.09*(3-j)+.046*tier,.62+.09*(3-j)+.046*tier,brush.leave);
   double size=birth*(1-lost);
   double open=swap*smooth(1+.74*u,3.55+.36*u,s)*(1-smooth(7+.36*u+.22*tier,8.12+.36*u+.22*tier,s));
   double roll=.068*sin(phase*PI/2.4)+.022*sin(phase*2.62)+.082*p.jump-.108*p.land+.075*p.fall+.023*p.hurt*sin(t*9-j);
   double sweep=.025+.31*p.run+.87*fold+.105*p.stop+.078*side*p.turn+.025*sin(phase*2.4);
   double lift=.031*sin(phase*1.9)+.08*p.fall-.035*p.land;
   V base=rest(plan[0],plan[1],side,tier,roll,sweep,lift);
   V tip=rest(plan[2],plan[3],side,tier,roll,sweep,lift);
   V axis=tip.sub(base),mid=base.lerp(tip,.5);
   int index=tier*4+j+(side<0?12:0);
   double theta=index*PI/12+s*.78;
   double crownRadius=j%2==0?.93:1.04;
   V crown=AccessoryArt.circle(theta,crownRadius,1.19+.048*sin(s*2)+.066*cos(index*PI));
   mid=mid.lerp(crown,open).add(v(side*(.15+.15*sin(theta)),.23*cos(theta)+.19,.25).mul(1-birth))
     .add(v(side*.26,-.43*lost,.2).mul(lost)).add(v(0,0,.044*j*(1-open)));
   double gild=p.pair(2)?.54*(.5+.5*cos(t*3-j*.9)):0;
   int edge=mix(GOLD,AccessoryArt.hue(t*.66+j*.27),gild);
   if(size<.012){
    if(brush.enter>seed&&brush.leave==0)brush.particle(mid,.044,edge,.96);
    continue;
   }
   V dir=axis.norm();
   if(p.pair(0)){
    double angle=atan2(dir.y(),abs(dir.x()));
    double turn=(rint(angle*4/PI)*PI/4-angle)*pow(brush.swirl,4);
    dir=dir.rotZ(side*turn);
   }
   double angle=side*(.21+.07*sin(phase*1.6)+.19*u);
   V across=v(0,0,1).cross(dir).norm().mul(side);
   if(open>0){
    // Bend toward a fixed meridian first. A moving slerp target can
    // change hemisphere halfway through the blend and flip a facet.
    V target=AccessoryArt.circle(theta,.43,1).norm();
    var raised=basis(v(.43*side,1,0).norm(),v(-side,.43,0).norm());
    var orientation=basis(dir,across).slerp(raised,open);
    double offset=IEEEremainder(index*PI/12+5.5*.78-(side<0?PI:0),2*PI);
    double spin=-open*(offset+(s-5.5)*.78);
    dir=rotated(orientation,1,0).rotY(spin);
    across=rotated(orientation,0,1).rotY(spin);
    if(open>.4){
     V root=crown.sub(target.mul(.29));
     V edgePoint=AccessoryArt.circle(theta+PI/12,j%2==0?1.04:.93,crown.y()-.132*cos(index*PI)).sub(AccessoryArt.circle(theta+PI/12,.43,1).norm().mul(.29));
     glow.line(root,edgePoint,.013,color(0xffdf8f,smooth(.4,1,open)));
    }
   }
   V depth=dir.cross(across).norm();
   across=across.mul(cos(angle)).add(depth.mul(sin(angle)));
   depth=dir.cross(across).norm();
   double len=(axis.len()*(1-open)+(.59+.14*cos(index*PI))*open)*size;
   V foot=mid.sub(dir.mul(.5*len));
   double width=(tier==0?.181:tier==1?.151:.128)*(1-.31*u)*size*(1-.38*open);
   double pulse=.53+.34*cos(t*2.12-j*.88-lag)+.36*swap;
   V socket=foot.add(dir.mul(len*.17));
   if(last!=null&&open<.91&&size>.2){
    V elbow=last.lerp(socket,.52).add(v(0,.026*sin(phase*3),.046));
    int c=color(ICE,(1-open)*size*.87);
    glow.line(last,elbow,.009,c);glow.line(elbow,socket,.009,c);
   }
   last=socket;
   pinion(foot,dir.mul(len),across.mul(width),depth.mul(width*.39),size,edge,pulse,tier,j);
   if(lost>0)for(int i=0;i<3;i++)brush.particle(mid.add(v(side*.19*sin(i*2+j),i*.15-.28,lost*.3)),.03,i==1?GOLD:SILVER,sin(PI*lost));
  }
 }
 private static org.joml.Quaterniond basis(V x,V y){
  V z=x.cross(y);
  return new org.joml.Quaterniond().setFromNormalized(new org.joml.Matrix3d(
   x.x(),x.y(),x.z(),y.x(),y.y(),y.z(),z.x(),z.y(),z.z()));
 }
 private static V rotated(org.joml.Quaterniond q,double x,double y){
  var out=q.transform(new org.joml.Vector3d(x,y,0));return v(out.x,out.y,out.z);
 }
 private V rest(double x,double y,int side,int tier,double roll,double sweep,double lift){
  double pivot=-.16-.17*tier;
  double reach=(x-.22)*(1+flight*(tier==0?.5:tier==1?.36:-.18))*(1-.35*fold);
  double rise=(y-pivot)*(1-flight*(tier==0?.64:.23))*(1-.57*fold);
  if(rise>0)rise*=p.ceiling;
  double dx=reach*cos(roll)-rise*sin(roll);
  double dz=.1+.058*tier+reach*sin(sweep)+flight*(tier==2?.96:.34)*x;
  return v(side*min(2.22,.22+dx*cos(sweep)),pivot+lift+rise*cos(roll)+reach*sin(roll),brush.back+dz*p.rear);
 }
 private void pinion(V a,V d,V w,V z,double alpha,int metal,double pulse,int tier,int j){
  V root=a.sub(w.mul(.22)),heel=a.add(d.mul(.19)).sub(w.mul(.99));
  V cut=a.add(d.mul(.59)).sub(w.mul(.7)),point=a.add(d).add(w.mul(.13));
  V arch=a.add(d.mul(.58)).add(w.mul(.83)),brow=a.add(d.mul(.16)).add(w.mul(.68));
  V[] rim={root,heel,cut,point,arch,brow};
  V center=a.add(d.mul(.33));
  if(brush.tiny){
   shell.quad(root,heel,point,arch,color(tier==1?SILVER:IVORY,alpha));
   shell.triangle(root,brow,arch,color(metal,alpha));return;
  }
  int c=mix(IVORY,SILVER,.1+tier*.16+j*.05);
  for(int i=0;i<6;i++){
   V one=rim[i],two=rim[(i+1)%6],th=z.mul(.24);
   shell.quad(one.sub(th),two.sub(th),two.add(th),one.add(th),color(i==4||i==5?metal:INK,alpha));
   for(int f:SIDES){
    V ridge=center.add(z.mul(f)),offset=th.mul(f);
    int rgb=switch(i){case 0->metal;case 5->mix(IVORY,metal,.31);case 1->mix(SILVER,INK,.43);case 2->mix(c,INK,.23);case 3->0xfffbef;default->c;};
    shell.triangle(one.add(offset),two.add(offset),ridge,color(rgb,alpha));
   }
  }
  if(brush.low)return;
  for(int f:SIDES){
   V crest=center.add(z.mul(f*1.09)),start=a.add(d.mul(.145)).add(z.mul(.77*f));
   V tip=point.add(z.mul(.3*f));
   shell.line(start,crest,.013*alpha,color(metal,alpha));
   shell.line(crest,crest.lerp(tip,.74),.009*alpha,color(metal,alpha));
   V gem=crest.add(z.mul(.21*f));
   if(!brush.low){
    V base=crest.lerp(tip,.22);
    V flare=arch.add(z.mul(.31*f));
    V detail=crest.lerp(flare,.72);
    shell.line(base,detail,.007*alpha,color(metal,alpha));
    shell.line(detail,crest.lerp(tip,.43),.006*alpha,color(INK,alpha));
   }
   V top=gem.add(d.mul(.091)),bottom=gem.sub(d.mul(.091)),left=gem.sub(w.mul(.29)),right=gem.add(w.mul(.29));
   shell.quad(bottom,left,top,right,color(0x5c5387,alpha));
   glow.quad(gem.lerp(bottom,.72),gem.lerp(left,.67),gem.lerp(top,.72),gem.lerp(right,.67),color(ICE,alpha*min(1,pulse+.33)));
  }
 }
}

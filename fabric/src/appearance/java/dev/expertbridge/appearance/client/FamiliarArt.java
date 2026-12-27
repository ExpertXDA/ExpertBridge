package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;

/** Bind space faces -Z. World and clipped wardrobe sample the same articulated pose. */
final class FamiliarArt {
 record Frame(Mesh body,Mesh emission,Mesh haze){
  void submit(PoseStack pose,SubmitNodeCollector out,int light){
   body.submit(pose,out.order(4),Timeline.WHITE,false,light);
   emission.submit(pose,out.order(5),Timeline.WHITE,true);
   haze.submit(pose,out.order(6),Timeline.GLINT,true);
  }
 }
 record Pose(Familiars.Definition def,String action,double elapsed,double clock,long seed,
             double gait,double speed,double turn,double night,double space,boolean airborne,boolean low,boolean dim){}
 final Mesh m=new Mesh(),e=new Mesh(),g=new Mesh();
 final Pose p;
 final double u,t,w,idle,fast;
 final String a;
 final boolean low;
 double opacity=1,blink,sleep,smile;
 static final double TAU=2*PI;
 record Bone(V origin,V x,V y,V z){
  V at(double a,double b,double c){return origin.add(x.mul(a)).add(y.mul(b)).add(z.mul(c));}
  V at(V v){return at(v.x(),v.y(),v.z());}
  V dir(V v){return at(v).sub(origin);}
  Bone joint(double a,double b,double c,double pitch,double yaw,double roll){
   return new Bone(at(a,b,c),dir(v(1,0,0).rotX(pitch).rotY(yaw).rotZ(roll)),
    dir(v(0,1,0).rotX(pitch).rotY(yaw).rotZ(roll)),dir(v(0,0,1).rotX(pitch).rotY(yaw).rotZ(roll)));
  }
  Bone move(double a,double b,double c){return new Bone(at(a,b,c),x,y,z);}
 }
 static final int[][] FACES={{0,2,3,1},{4,5,7,6},{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3}};
 static final Bone ROOT=new Bone(ZERO,v(1,0,0),v(0,1,0),v(0,0,1));
 private FamiliarArt(Pose pose){
  p=pose;a=p.action;low=p.low;m.compact=low;e.compact=low;
  int duration=is("answer","tilt","echo")?3000:is("mirror")?4000:a.equals("awakening")?20000:p.def.duration(a);
  u=duration>0?clamp(p.elapsed*1000/duration,0,1):0;
  t=is("rewind")?Familiars.owlTime(p.elapsed):p.clock;
  idle=sin(t*3.1);fast=clamp(p.speed/5,0,1);
  w=smooth(0,.19,u)*(1-smooth(.78,1,u));
  sleep=is("hold")?smooth(.02,.6,p.elapsed):is("sleep","nap")?smooth(0,.65,p.elapsed)*(1-smooth(.94,1,u)):0;
  if(is("recall"))sleep=smooth(.03,.62,u);
  smile=is("pet","feed","yawn","stretch","wake")?w:0;
  blink=max(max(sleep,smile),smooth(.991,1,cos(1.84*t+p.seed%29)));
 }
 boolean is(String... keys){for(String k:keys)if(k.equals(a))return true;return false;}
 int c(int rgb){return color(rgb,opacity);}
 int lit(int rgb,double amount){return color(rgb,opacity*amount*(p.dim?.55:1));}
 static Frame distant(Pose pose){
  var art=new FamiliarArt(pose);art.silhouette();
  return new Frame(art.m,art.e,art.g);
 }
 void silhouette(){
  var motion=p.def.motion();
  boolean owl=motion==Familiars.Motion.PERCH,fox=motion==Familiars.Motion.GROUND,dragon=motion==Familiars.Motion.WING;
  Bone b=ROOT.joint(0,(fox?.23:.12)+.024*idle,0,0,.09*idle,p.turn*.15);
  if(motion==Familiars.Motion.DRIFT){
   for(int i=0;i<4;i++){
    V a=b.at(v(.163,0,0).rotY(i*PI/2+t)),z=b.at(v(.163,0,0).rotY((i+1)*PI/2+t));
    m.triangle(a,z,b.at(0,.27,0),c(0x282042));m.triangle(z,a,b.at(0,-.26,0),c(0x100e23));
   }
   patch(e,b,0,0,-.166,.021,.062,lit(0xe4ccff,1));return;
  }
  int tone=owl?0x936b46:dragon?0x485c9a:fox?0xe1e7fa:0x211c37;
  int accent=owl?0xffcd6b:dragon?0xffea9c:fox?0x89bceb:0xfa87ca;
  form(b,0,0,0,.16,owl?.211:.134,owl?.14:.251,tone);
  Bone head=b.move(0,owl?.21:.092,owl?-.04:-.235);
  form(head,0,0,0,.184,.146,.136,tone);
  for(int s:new int[]{-1,1}){
   patch(e,head,s*.092,.025,-.138,.029,.036,lit(accent,1));
   if(fox||dragon||owl)form(head,s*.112,.169,0,.041,.067,.048,accent);
   else for(int i=-1;i<=1;i++)m.line(head.at(.17*s,.06*i,0),head.at(.28*s,.12*i,.05),.022,c(accent));
   if(owl||dragon){
    V tip=b.at(s*(owl?.39:.54),.23*sin(6*t),.17);
    m.triangle(b.at(.09*s,.05,-.13),tip,b.at(.132*s,-.08,.22),c(tone));
    m.line(b.at(.09*s,.05,-.13),tip,.018,c(accent));
   }else form(b,.11*s,-.124,.083*sin(p.gait)*s,.047,.104,.053,tone);
  }
  if(!owl)m.line(b.at(0,0,.17),b.at(.11*idle,fox?.21:0,.51),fox?.106:.046,c(accent));
 }
 static Frame sample(Pose pose){
  var art=new FamiliarArt(pose);art.draw();return new Frame(art.m,art.e,art.g);
 }
 // Octagonal cross sections with a flat face for pixel eyes. Bevels share exact seams.
 void form(Bone b,double x,double y,double z,double X,double Y,double Z,int rgb){
  if(low){
   V[] corners=new V[8];
   for(int i=0;i<8;i++)corners[i]=b.at(x+((i&1)==0?-X:X),y+((i&2)==0?-Y:Y),z+((i&4)==0?-Z:Z));
   for(int i=0;i<FACES.length;i++){
    int[] q=FACES[i];
    m.quad(corners[q[0]],corners[q[1]],corners[q[2]],corners[q[3]],shade(c(rgb),.74+.061*i));
   }
   return;
  }
  double[] xs={-.68,.68,1,1,.68,-.68,-1,-1},zs={-1,-1,-.67,.67,1,1,.67,-.67};
  V[] prev=null;
  for(int j=0;j<4;j++){
   V[] ring=new V[8];double k=j==0||j==3?.76:1,yy=j==0?-1:j==1?-.61:j==2?.61:1;
   for(int i=0;i<8;i++)ring[i]=b.at(x+X*k*xs[i],y+Y*yy,z+Z*k*zs[i]);
   for(int i=0;i<8;i++){
    int n=(i+1)%8;
    if(prev!=null)m.quad(prev[i],ring[i],ring[n],prev[n],shade(c(rgb),(j==1?.66:j==2?.94:1.13)*(1-.05*(i%3))));
    if(j==0)m.triangle(b.at(x,y-Y,z),ring[i],ring[n],shade(c(rgb),.56));
    if(j==3)m.triangle(b.at(x,y+Y,z),ring[n],ring[i],shade(c(rgb),1.16));
   }
   prev=ring;
  }
 }
 void patch(Mesh mesh,Bone b,double x,double y,double z,double width,double height,int tint){
  mesh.quad(b.at(x-width,y-height,z),b.at(x-width,y+height,z),b.at(x+width,y+height,z),b.at(x+width,y-height,z),tint);
 }
 void eye(Bone head,double x,double y,double z,double size,int iris,boolean vertical){
  double h=size*(1-.94*blink);
  patch(m,head,x,y,z,size*.88,h*1.14,c(0x0b1021));
  if(blink>.8)return;
  patch(e,head,x,y,z-.001,size*.69,h*.91,lit(iris,1));
  patch(m,head,x-signum(x)*.003,y,z-.002,size*(vertical?.14:.34),h*.65,c(0x0e1128));
  if(!low)patch(e,head,x-.006,y+h*.51,z-.003,size*.21,h*.22,lit(0xffffff,1));
 }
 void star(V at,double r,int rgb){
  for(int i=0;i<4;i++){
   double angle=i*PI/2;
   V end=at.add(v(0,r,0).rotZ(angle)),side=v(.24*r,0,0).rotZ(angle);
   e.triangle(at.sub(side),end,at.add(side),lit(rgb,.99));
  }
  if(!low)g.halo(at,r*1.7,lit(rgb,.34));
 }
 void draw(){
  if(is("awakening")){awakening();return;}
  boolean enter=is("summon","respawn"),leave=is("death","recall");
  opacity=enter?smooth(.03,.46,u):leave?1-smooth(.42,1,u):1;
  double fold=is("chase","hunt","shadow")?w:0;
  if(p.def.motion()==Familiars.Motion.WING&&(enter||leave)){
   double birth=enter?u:1-u;
   opacity=1;
   double power=smooth(0,.15,birth)*(1-smooth(.25,.68,birth));
   if(power>.01){
    star(v(0,.03,0),.21*power,0xffefb4);
    for(int i=0;i<9;i++){
     double r=.41*birth,phi=i*TAU/9+t*.87;
     e.spark(v(r*cos(phi),r*sin(phi),.12*sin(2*phi)),.017,lit(0xbdeeff,power));
    }
   }
   opacity=smooth(.17,.57,birth);
  }
  double roll=is("tumble","trick")?TAU*smooth(.16,.88,u):0;
  if(is("feed")&&p.def.motion()==Familiars.Motion.SWIM)roll=TAU*smooth(.47,.96,u);
  if(enter&&isFlying())roll=TAU*smooth(.2,.8,u);
  double lift=(is("jump","moth","hunt","play")?.24:0)*pow(sin(PI*u),2);
  double loop=is("trick")||is("respawn")&&p.def.motion()==Familiars.Motion.WING?TAU*smooth(.1,.9,u):0;
  lift+=.31*(1-cos(loop));
  if(p.def.motion()==Familiars.Motion.GROUND){
   if(p.airborne&&!is("hold","swim"))lift+=.093*(1-cos(6*t));
   if(is("sprint"))lift+=.18*pow(sin(PI*u),2);
   if(is("hunt"))lift+=.29*pow(sin(PI*smooth(.25,.72,u)),2)-.034*w;
   if(is("chase","stretch"))lift-=.047*w;
  }
  if(enter)lift+=.16*sin(PI*u);
  if(is("rewind"))lift=.32*sin(rewindPath()*PI/2);
  if(is("breath","sneeze"))lift+=.16*w;
  if(is("sneak"))lift-=.032;
  if(is("swim"))lift+=.063*sin(5*t);
  double x=is("rewind")?.43*sin(PI*rewindPath()):is("play","moth")?.16*w*sin(TAU*u):0;
  if(is("hurt","fright"))x+=.047*sin(19*u)*w;
  double yaw=(is("rewind")?sin(PI*rewindPath())*.95:0)+4*PI*smooth(.08,.84,u)*foldSign()+sleep*.46;
  if(is("breath","sneeze"))yaw+=1.84*smooth(.0,.28,u)*(1-smooth(.83,1,u));
  double pitch=leave?.38*u:is("swim")?.15*sin(t*5):is("sneak")?.13:0;
  if(is("fall"))pitch-=.58*w;
  if(is("eat"))pitch-=.26*w;
  if(is("stretch","wake"))pitch+=.23*w*sin(TAU*u);
  if(is("death"))pitch=-.46*u;
  if(is("rewind")){roll=0;pitch=0;}
  double tremor=is("shake")?.17*w*sin(32*u):enter&&p.def.motion()==Familiars.Motion.GROUND?.15*smooth(.55,.65,u)*(1-smooth(.85,1,u))*sin(43*u):0;
  var root=ROOT.joint(x*p.space,lift*p.space+(p.airborne?.019*idle:0)-sleep*.045,-.31*sin(loop)*p.space,pitch+loop,yaw,roll+(is("rewind")?0:p.turn*.28)+tremor);
  switch(p.def.motion()){
   case SWIM->axolotl(root,fold,enter);
   case WING->dragon(root,fold,enter);
   case GROUND->fox(root,fold,enter);
   case DRIFT->shard(root,enter,leave);
   case PERCH->owl(root,enter,leave);
  }
  if(is("feed","play","moth","shadow")&&!(p.def.motion()==Familiars.Motion.DRIFT&&is("play"))){
   double q=smooth(.04,.53,u),r=.037*(is("feed")?1-smooth(.44,.55,u):w);
   if(r>.001){
    V at=is("feed")?v(.21*(1-q),.09+.13*sin(PI*q),-.56+.26*q):v(.32*cos(TAU*u),.10+.18*sin(PI*u),-.34+.16*sin(TAU*u));
    switch(p.def.motion()){
     case WING->star(at,r*1.7,0xffed91);
     case SWIM->{m.sphere(at,r,3,7,c(0x57cde4));if(is("feed"))m.triangle(at,at.add(v(-2*r,r,0)),at.add(v(-2*r,-r,0)),c(0xff8653));}
     case GROUND->{if(is("feed")){m.sphere(at,r,3,7,c(0xd73579));m.line(at,at.add(v(.01,.06,0)),.007,c(0x74bc74));}
       else for(int s:new int[]{-1,1})e.triangle(at,at.add(v(s*r*1.3,r*sin(34*t),0)),at.add(v(s*r,-r,0)),lit(0xbefaff,.9));}
     default->m.sphere(at,r,4,8,c(0x0b0d1e));
    }
   }
  }
 }
 boolean isFlying(){return p.def.motion()==Familiars.Motion.WING||p.def.motion()==Familiars.Motion.SWIM;}
 double foldSign(){return is("chase")||is("hunt")&&p.def.motion()==Familiars.Motion.WING?1:0;}
 void paws(Bone b,int rgb,int foot,double length,boolean land,boolean wave){
  for(int s:new int[]{-1,1})for(int j:new int[]{-1,1}){
   double phase=p.gait+(s*j<0?PI:0);
   double stride=land?.78*min(1,p.speed*3)*sin(phase):.27*sin(t*5+s+j)-fast*.64;
   double reach=j<0&&s>0?(wave?sin(PI*u)*(1.9+.3*sin(24*u)):is("scratch")?1.55*w:0):0;
   var leg=b.joint(s*.075,-.026,j*.089,stride-sleep*.88,0,s*((land?.09:.52)+reach));
   V knee=leg.at(0,-length*.54,.008);
   m.tube(List.of(leg.origin,knee),new double[]{land?.052:.036,land?.039:.027},6,c(rgb));
   var ankle=leg.joint(0,-length*.54,.008,-stride*.54-.20,0,0);
   V end=ankle.at(0,-length*.46,-.013);
   m.tube(List.of(knee,end),new double[]{land?.039:.026,land?.030:.021},6,c(land?0xb7cbea:rgb));
   m.box(end,v(land?.036:.024,land?.023:.017,land?.047:.031),ZERO,c(foot));
   if(land&&!low)for(int toe=-1;toe<=1;toe++)m.box(end.add(v(.019*toe,-.009,-.038)),v(.007,.009,.012),ZERO,c(0xc8dafa));
  }
 }
 void axolotl(Bone b,double fold,boolean enter){
  int graphite=0x323344;
  form(b,0,0,0,.098,.069,.151,graphite);
  var head=b.joint(0,.012,-.167,smile*.38-.13*sleep+.055*idle,p.turn*.6+.22*w*sin(9*u),is("tilt")?.51*w:is("curious")?.33*w*sin(10*u):0);
  if(is("answer"))AccessoryArt.heart(e,head.at(0,.18+.18*u,0),.087*w,0xff89bc,w);
  form(head,0,0,0,.144,.091,.111,0x414456);
  form(head,0,-.055,-.032,.122,.034,.081,0x53566b);
  var jaw=head.joint(0,-.046,-.06,-.48*(is("eat","yawn","feed","stretch","wake")?w:0),0,0);
  patch(m,jaw,0,0,-.055,.035,.005,c(0x16131e));
  for(int s:new int[]{-1,1}){
   int tint=s<0?0x76dcff:0xf783cd;
   eye(head,s*.077,.009,-.113,.023*(1+(is("fall")?.45*w:0)),tint,false);
   patch(m,head,s*.089,-.026,-.114,.022,.005,c(mix(tint,graphite,.35)));
   for(int n=-1;n<=1;n++){
    double angle=s*(.87*n+.13*idle+.17*sin(5*t+n)-.4*sleep);
    var stalk=head.joint(.106*s,.03*n,.018,0,-s*(.33+.48*fast+.6*(is("hurt","sneak")?1:0)),angle);
    m.line(stalk.origin,stalk.at(.115*s,0,0),.012,c(mix(0x593a6f,tint,.61)));
    for(int k=1;k<=(low?1:4);k++){
     double x=.024+k*.019;
     m.line(stalk.at(x*s,0,0),stalk.at((x+.036)*s,.032-.003*k,.008),.008,c(tint));
     if(!low)m.line(stalk.at(x*s,0,0),stalk.at((x+.029)*s,-.025,.006),.006,c(tint));
    }
   }
  }
  paws(b,graphite,0x68647a,.084,false,enter||is("wave"));
  Bone tail=b.move(0,0,.117);
  for(int i=0;i<6;i++){
   double angle=(.18+.08*fast)*sin(t*3.49+p.gait*.3-.75*i)+.57*sleep+.42*fold-p.turn*.15;
   tail=tail.joint(0,0,0,.055*cos(4*t-i),angle,0);
   double r=.055-i*.008;
   m.tube(List.of(tail.origin,tail.at(0,0,.057)),new double[]{r,r-.006},6,c(graphite));
   m.quad(tail.at(0,-r,0),tail.at(0,.075,0),tail.at(0,.075-i*.007,.057),tail.at(0,-r,.057),lit(0x697898,.68));
   tail=tail.move(0,0,.055);
  }
 }

 void dragon(Bone b,double fold,boolean enter){
  int scale=0x304485;
  form(b,0,0,0,.117,.103,.18,scale);form(b,0,-.041,-.052,.085,.078,.147,0xa9b8de);
  double chest=is("breath")?w:0;
  if(chest>0)g.halo(b.at(0,.01,-.19),.23,lit(0x82dfff,chest*.7));
  Bone neck=b.joint(0,.043,-.119,.15*idle+.32*smile,0,0);
  form(neck,0,.038,-.048,.078,.112,.085,0x444891);
  var head=neck.joint(0,.108,-.106,.36*(is("roar","attack")?w:0)-.44*(is("sneeze")?sin(PI*2*u)*w:0),p.turn+.8*fold,.12*idle);
  form(head,0,0,0,.125,.11,.115,0x4757aa);
  form(head,0,-.034,-.107,.078,.041,.064,0x697ac0);
  var jaw=head.joint(0,-.05,-.076,-.5*(is("sneeze","roar","attack","breath","feed")?w:0),0,0);
  form(jaw,0,-.026,-.036,.068,.018,.061,0xb8cdef);
  star(head.at(0,.063,-.118),.035,0xf6fdff);
  double wingT=t*8.4+1.12*fast*sin(t*4)+(is("hurt")?5*w*sin(u*13):0);
  for(int s:new int[]{-1,1}){
   eye(head,s*.071,.011,-.119,.029,0x65eaff,true);
   m.tube(List.of(head.at(s*.074,.062,.015),head.at(s*.115,.13,.057),head.at(s*.122,.162,.148)),new double[]{.037,.024,.002},6,c(0xdfe9ff));
   double foldWing=max(sleep*.92,enter?1-smooth(.26,.65,u):0)+(is("recall")?.95*u:0)+(is("sneak","swim")?.64:0);
   var arm=b.joint(s*.074,.059,-.07,0,-s*foldWing*1.14,s*(.42+.5*sin(wingT))*(1-foldWing));
   var elbow=arm.joint(.231*s,.081,.028,0,s*.14,s*(.41*sin(wingT-.65)-.31));
   V tip=elbow.at(s*.323,-.019,.026);
   m.line(arm.origin,elbow.origin,.026,c(0x5569bc));m.line(elbow.origin,tip,.016,c(0x8e9ae9));
   V[] ribs={b.at(.089*s,0,.122),arm.at(s*.227,-.06,.364),elbow.at(s*.191,-.052,.31),elbow.at(s*.29,-.06,.188),tip};
   for(int i=1;i<ribs.length;i++){
    V end=ribs[i],prev=ribs[i-1];
    if(i==1)m.triangle(arm.origin,elbow.origin,prev,c(scale));
    m.line(elbow.origin,end,.008,c(0x6681d2));
    V mid=prev.lerp(end,.5).lerp(elbow.origin,.15).add(v(0,.024*sin(wingT-.9),0));
    m.quad(elbow.origin,prev,mid,end,lit(mix(0x353980,0x8b66ca,.5+.49*sin(t+i)),.81));
    if(low)continue;
    V old=null;
    for(int k=0;k<6;k++){
     V spot=prev.lerp(end,.2+.6*rand(38,i,k)).lerp(elbow.origin,.29+.57*rand(8,k,i)+.047*cos(t+k)).add(v(0,.008,0));
     e.spark(spot,k==1?.013:.006,lit(0xaceaff,.69+.3*sin(t+k)));
     if(old!=null&&k<3)e.line(old,spot,.0014,lit(0xa6cfff,.62));
     old=spot;
    }
   }
  }
  paws(b,scale,0xa6c6ee,.12,false,false);
  var tail=b.move(0,0,.129);
  for(int j=0;j<7;j++){
   tail=tail.joint(0,0,0,.085*sin(4*t-j)-.035,.13*sin(3*t-.6*j)+sleep*.55+fold*.38,0);
   double r=.065-.008*j;
   m.tube(List.of(tail.origin,tail.at(0,0,.063)),new double[]{r,r-.007},6,c(mix(scale,0x8582c6,j*.11)));
   tail=tail.move(0,0,.062);
  }
  star(tail.origin,.058,0xffef99);
  if(is("breath","sneeze","summon","recall")){
   double q=is("recall")?1-u:u;
   V source=head.at(0,-.063,-.17);
   V last=source;
   for(int i=0;i<20;i++){
    double d=(i/20d+2*q)%1;
    V pt=is("breath","sneeze")?head.at(.068*sin(i+t*13)*d,-.063+d*(.04*sin(i*.83+t*9)+.12),-.17-d*(chest>.1?.87:.32)):
     b.at(.46*cos(i*2.4)*q,.25*sin(i*.9)*q,.35*sin(i)*q);
    double power=is("breath","sneeze")?smooth(.28,.43,u)*(1-smooth(.71,.91,u)):1-smooth(.2,.62,q);
    e.spark(pt,.022,lit(0xadf4ff,power));
    if(i<7&&!is("sneeze"))e.line(last,pt,.003,lit(0x91ceff,.62*power));last=pt;
   }
   if(chest>0){
    var path=new ArrayList<V>();double[] radii=new double[11];
    for(int k=0;k<=10;k++){double f=k*.1;path.add(head.at(.05*sin(t*9+f*7)*f,-.063+.13*f*f,-.17-.87*f*w));radii[k]=.004+.023*sin(PI*f);}
    m.tube(path,radii,7,lit(0x678eff,.45*smooth(.26,.42,u)*(1-smooth(.67,.89,u))));
   }
  }
 }
 void fox(Bone root,double fold,boolean enter){
  int snow=0xdce9fa;
   double sniff=is("sniff")?smooth(.7,1.4,p.elapsed)*(1-smooth(3.2,3.8,p.elapsed)):0;
   double sneeze=is("sniff")?smooth(3.25,3.64,p.elapsed)*(1-smooth(3.64,4.14,p.elapsed)):0;
  var b=root.joint(0,0,0,is("hunt")?-.46*w*sin(6*u):0,0,is("chase")?1.2*smooth(.7,.85,u)*(1-smooth(.89,1,u)):0);
  form(b,0,0,0,.109,.10,.176,0xc0d5ef);
  form(b,0,.024,-.119,.129,.124,.088,snow);
  var head=b.joint(0,.107,-.187,.15*idle-.52*sniff-.10*sniff*sin(p.elapsed*17)+.54*sneeze*sin(p.elapsed*19)+.36*smile+.61*(is("moon")?w:0),p.turn*.58+.32*fold,.11*sin(t*2.6));
  form(head,0,0,0,.143,.116,.124,snow);
  form(head,0,-.043,-.124,.083,.045,.066,0xf8faff);
  form(head,0,-.023,-.187,.032,.018,.013,0x334668);
  if(is("lick","feed","yawn"))patch(m,head,0,-.065,-.194,.012,.021*w,c(0xf389a8));
  for(int s:new int[]{-1,1}){
   eye(head,s*.077,.004,-.126,.024,0x51b2ea,false);
   var ear=head.joint(s*.076,.057,-.015,.15*sin(t*4+s),0,s*(-.28+.17*sin(5*t+s)+(is("mirror","echo")?.23*w*sin(t*12+s):0)-.9*max(sleep,is("hurt","hunt")?w:0)));
   V apex=ear.at(0,.177,.024);
   m.tube(List.of(ear.origin,ear.at(0,.073,0),apex),new double[]{.062,.056,.003},5,c(0xa8c1e0));
   m.triangle(ear.at(-.035,.034,-.054),ear.at(0,.152,-.004),ear.at(.035,.034,-.054),c(0xdcb6f1));
   for(int j=0;j<3;j++)m.triangle(head.at(s*.086,.016-j*.022,-.096),head.at(s*.167,-.037-j*.022,-.09),head.at(s*.07,-.068,-.12),c(0xf7fbff));
  }
  crescent(head.move(0,.062,-.129),.027,.007,.5+.49*p.night);
  paws(b,snow,0x859ec8,.17,!p.airborne&&!is("hold"),is("moth","scratch"));
  var tail=b.move(0,.0,.137);
  var fur=new ArrayList<V>();double[] radii=new double[8];fur.add(tail.origin);radii[0]=.046;
  for(int j=0;j<7;j++){
   double r=.046+.069*sin(PI*(j+.45)/7);
   tail=tail.joint(0,0,0,-.13+.081*sin(t*4-.67*j)+.12*fast,.15*sin(t*4-j*.4)+.48*sleep+.38*fold+.21*max(smile,is("wag","respawn","mirror","echo")?w:0)*sin(t*12-.42*j)-p.turn*.24,0);
   if(!low)for(int side:new int[]{-1,1}){
    var tuft=tail.move(side*r*.65,.015,0);
    m.tube(List.of(tuft.origin,tuft.at(side*r*.32,.014,.036),tuft.at(side*r*.43,.02,.081)),
      new double[]{r*.41,r*.29,.001},5,c(j<4?0xc1d4f1:0xf9fcff));
   }
   tail=tail.move(0,0,.056);fur.add(tail.origin);radii[j+1]=j==6?.012:r;
  }
  m.tube(fur.subList(0,6),Arrays.copyOfRange(radii,0,6),8,c(0xc0d7fa));
  m.tube(fur.subList(5,8),Arrays.copyOfRange(radii,5,8),8,c(0xfafaff));
  if(!low)g.halo(tail.origin,.138,lit(0x8edfff,p.night*.28));
  if(enter)crescent(root.move(0,-.065,0),.24,.034,1-smooth(.24,.91,u));
  if(p.airborne&&!is("hold","swim"))e.ring(root.at(0,-.21,0),.175,.006,TAU,22,lit(snow,.82));
  if(p.night>.24||is("recall"))for(int i=0;i<6;i++)e.spark(tail.at(.10*sin(i*2.4),.15*((t*.56+i*.247)%1),.065*cos(i)),.008,lit(snow,p.night*.55+.33*w));
 }
 void crescent(Bone b,double r,double thick,double bright){
  List<V> line=new ArrayList<>();double[] width=new double[14];
  for(int i=0;i<14;i++){double f=i/13d,th=-.96+4.57*f;line.add(b.at(-r*cos(th),r*sin(th),0));width[i]=.001+thick*sin(PI*f);}
  e.tube(line,width,5,lit(0x94d8ff,bright));
 }

 void shard(Bone b,boolean enter,boolean leave){
  double divide=is("play","split")?w:0;
  if(is("shadow"))b=b.joint(.1*w,.08*w,-.24*w,.37*w,-.31*w,.18*w);
  if(enter||sleep>0||is("death","wake")){
   double pool=enter?sin(PI*u):is("death")?sin(PI*u):is("wake")?1-u:sleep;
   m.pond(v(0,-.23,0),.26*pool,t,3,16,c(0x0c1020));
  }
  if(is("wake","death"))b=b.move(0,-.2*(is("death")?u:1-u),0);
  if(is("recall"))m.sphere(b.at(0,-.16,0),.088*sin(PI*u),5,8,c(0x181a30));
  b=b.move(0,-.18*sleep-(enter?.22*(1-smooth(.16,.84,u)):0),0);
  for(int s:new int[]{-1,1}){
   if(s==1&&divide==0)continue;
   Bone body=b.joint(s*divide*.17,.03*sin(5*t+s)*divide,0,0,s*.18*divide,.1*idle);
   double r=(1-.31*divide)*(1-.68*sleep)*(is("scare")?1+.35*w:is("fright")?1-.36*w:1);
   V top=body.at(0,.14*r,0);
   m.tube(List.of(body.at(.035*sin(4*t),-.239*r,.08*fast),body.at(0,-.093*r,.018),body.at(0,.04*r,0),top,body.at(0,.153*r,0)),
    new double[]{.003,.094*r,.157*r,.108*r,.001},low?7:13,c(0x111321));
   for(int side:new int[]{-1,1}){
    var horn=body.joint(side*.072*r,.097*r,0,leave?-u*1.17:0,0,.06*idle);
    m.tube(List.of(horn.origin,horn.at(.077*side*r,.087*r,0),horn.at(.061*side*r,.16*r,.016),horn.at(.021*side*r,.195*r,.025)),new double[]{.05*r,.032*r,.016*r,.001},6,c(0x212435));
    var face=body.joint(side*.061*r,.034*r,-.144*r,0,-side*.29,side*(is("grin")?.47*w:-.13));
    double wide=is("hurt","fright","scare")?1+.56*w:1;
    patch(e,face,0,0,0,.024*r*wide,.041*r*wide*(1-.94*blink),lit(0xf4fdff,1));
    if(!low)g.halo(face.origin,.063*r,lit(0xbdeaff,.24));
   }
   for(int i=0;i<(low?3:7);i++){
    double th=TAU*i/7;
    double reach=(is("attack","curious","pet","mimic")?w:0)*.26;
    if(i==0&&is("pet")&&w>.001){
     var coil=new ArrayList<V>();double[] radius=new double[15];
     for(int j=0;j<radius.length;j++){
      double f=j/14d,phase=f*PI*2.85+.48*sin(t*4);
      coil.add(body.at(.08+.059*f*w*sin(phase),-.10+.18*w*f+.052*w*cos(phase),-.04-w*(.45*f+.037*sin(phase))));
      radius[j]=(.028-.024*f)*w;
     }
     m.tube(coil,radius,6,c(0x2d314a));
    }
    m.tube(List.of(body.at(.07*cos(th),0,.07*sin(th)),body.at(.093*cos(th),-.124*r,.084*sin(th)),
      body.at((.11+reach)*cos(th)+.042*sin(4*t+i),-.20*r+reach*sin(t+i),.112*sin(th)+fast*.07),
      body.at(.11*cos(th)+.068*sin(t*4+i-1),-.27*r+reach,.11*sin(th)+.21*fast-reach)),
     new double[]{.036*r,.03*r,.016*r,.0005},5,c(i%2==0?0x171929:0x0a0b16));
   }
  }
 }
 void awakening(){
  double s=p.elapsed,open=smooth(2,6,s),rise=smooth(4.5,10,s),sink=smooth(15,19.7,s);
  double wave=(.985+.015*sin(5*t))*(1-sink),pool=smooth(2,5.9,s)*(1-smooth(18.25,20,s));
  if(pool>.001)m.pond(v(0,.012,0),pool*(1.71+.035*sin(4*t)),t,low?3:6,low?16:40,c(0x0a0c17));
  if(s<6){
   opacity=1-smooth(3.12,5.9,s);shard(ROOT.move(0,1.04-.67*open,0),false,false);opacity=1;
  }
  for(int i=0;i<(low?6:15);i++){
   double a=i*2.39996,q=(s*.55+i*.174)%1;
   m.sphere(v(.32*sin(a)*(1+open),1.08*(1-q),.32*cos(a)),.03*sin(q*PI),3,5,color(0x16172b,1-open));
   double amount=smooth(2+i*.14,6+i*.16,s)*(1-smooth(15+i*.114,18+i*.105,s));
   if(amount<.01)continue;
   List<V> path=new ArrayList<>();double[] widths=new double[low?6:13];
   for(int j=0;j<widths.length;j++){
    double f=(double)j/(widths.length-1),angle=a+.49*sin(4.2*f-t*.91+i)+.27*f;
    double dist=.36+(1.4+.46*sin(i))*sin(2.1*f)*amount;
    path.add(v(dist*cos(angle),.02+amount*f*(1.9+.83*sin(i*3.1)+.43*sin(t+f)),dist*sin(angle)));
    widths[j]=amount*(.214*pow(1-f,1.4)+.003);
   }
   m.tube(path,widths,low?4:8,c(i%3==0?0x202335:0x111322));
  }
  double k=(open*.22+rise*.78)*wave;
  if(k>.002){
   double unfurl=smooth(7.5,11,s)*(1-smooth(15,18,s));
   double lean=.13*sin(t*.97)*k;
   var crown=ROOT.joint(lean,.06+3.12*k,-.22*k*unfurl,-.075-.40*smooth(10,14,s),-.51*(1-smooth(9,14,s)),.06*sin(t));
   // Current rises through the waist. The mantle trails the turn of the head.
   int n=low?9:21;
   List<V> spine=new ArrayList<>(n);double[] girth=new double[n];
   for(int i=0;i<n;i++){
    double f=i/(n-1d),q=sin(PI*f),pulse=sin(4.5*t-f*7);
    spine.add(v(lean*f+.19*k*q*sin(t*1.3-f*5),f*crown.origin.y(),k*(.21*q-.22*f*f*unfurl)));
    girth[i]=k*(.245+.78*pow(1-f,5)+(.42+.048*pulse)*exp(-pow((f-.754)/.156,2))+.085*q);
   }
   m.tube(spine,girth,low?8:16,c(0x101220));
   for(int i=0;i<(low?4:11);i++){
    List<V> flow=new ArrayList<>(n);double[] edge=new double[n];
    for(int j=0;j<n;j++){
     double f=j/(n-1d),a=2.4*i+1.55*f+.27*sin(t*1.4-5*f+i);
     double r=girth[j]*(.87+.081*sin(f*PI+i));
     flow.add(spine.get(j).add(v(r*cos(a),0,r*sin(a))));
     edge[j]=k*(.006+(.056+.033*sin(t*2+i))*sin(PI*f));
    }
    m.tube(flow,edge,5,c(i%3==0?0x262940:0x191c30));
   }
   form(crown,0,0,0,.68*k,.61*k,.56*k,0x151828);
   for(int side:new int[]{-1,1}){
    for(int trail=0;trail<(low?2:4);trail++){
     List<V> arm=new ArrayList<>(n);double[] widths=new double[n];
     V shoulder=spine.get(3*(n-1)/4);
     for(int j=0;j<n;j++){
      double f=j/(n-1d),lag=t*1.83-f*4.9-trail*.71+side*.6;
      double span=.28+f*(.65+.74*unfurl)+.35*sin(PI*f)+.18*f*sin(lag);
      double height=.39*sin(f*PI*1.38)-f*(1.31-.38*unfurl+trail*.15)+.25*f*sin(lag+.8)+.53*f*f*f*unfurl;
      arm.add(shoulder.add(v(side*k*span,k*height,k*(.22*trail-.33-f*.34+.32*f*sin(lag-.72)))));
      widths[j]=k*(.002+(.34-.045*trail)*pow(1-f,1.43));
     }
     m.tube(arm,widths,low?5:9,c(trail%2==0?0x20243a:0x14162b));
    }
    for(int h=0;h<3;h++){
     var root=crown.move(.32*k*side,.17*k,h*.13*k);
     double scale=k*(1-.22*h);
     m.tube(List.of(root.origin,root.at(side*.52*scale,.37*scale,0),root.at(side*.62*scale,.94*scale,.11),root.at(side*.28*scale,1.29*scale,.2),root.at(side*.14*scale,1.50*scale,.32)),
      new double[]{.28*scale,.21*scale,.115*scale,.053*scale,.002},8,c(0x232839));
    }
    for(int j=0;j<4;j++){
     double alpha=smooth(6+j*.87+(side+1)*.19,6.52+j*.87+(side+1)*.19,s)*(1-smooth(17.37-.49*j-.15*side,19.54-.68*j-.15*side,s));
     var eye=crown.joint((.19+.057*j)*side*k,(-.19+.16*j)*k,-.57*k,0,0,.31*side);
     double width=k*(.095+.018*j),height=k*(.066-.004*j)*alpha;
     for(int slice=-4;slice<4;slice++){
      double x=slice*.25,y=x+.25,h1=height*(1-x*x),h2=height*(1-y*y);
      e.quad(eye.at(x*width,-h1,0),eye.at(x*width,h1,0),eye.at(y*width,h2,0),eye.at(y*width,-h2,0),lit(0xf1fcff,alpha));
     }
     g.halo(eye.origin,.215*k,lit(0xaccfff,.42*alpha));
    }
   }
  }
  for(int side:new int[]{-1,1})if(s>18)e.spark(v(side*.084,.065,0),.04,lit(0xffffff,smooth(18,18.6,s)*(1-smooth(19.2,19.86,s))));
 }
 void wheel(Bone b,double r,double angle,int teeth){
  List<V> rim=new ArrayList<>();double[] widths=new double[teeth*2+1];
  for(int j=0;j<widths.length;j++){
   double th=angle+PI*j/teeth;V point=b.at(cos(th)*r,sin(th)*r,0);rim.add(point);widths[j]=.12*r;
   if(j%2==0&&!low)m.line(point,b.at(cos(th)*r*1.18,sin(th)*r*1.18,0),r*.095,c(0xf3b24d));
   if(j%4==0)m.line(b.origin,point,.07*r,c(0xb4793e));
  }
  m.tube(rim,widths,4,c(0xffcc79));
 }
 double rewindPath(){return p.elapsed>=4.5?0:t;}
 void owl(Bone b,boolean enter,boolean leave){
  double open=enter?1-smooth(0,.75,u):leave?smooth(.14,1,u):is("repair")?w:0;
  double mech=t*(is("wind","sprint")?3:1)*(is("jam")?.14:1);
  if(is("jam","hurt"))mech+=.18*w*sin(39*t);
  if(leave)mech=t-p.elapsed+.32*(1-exp(-p.elapsed/.32));
  if(enter)mech=(t-p.elapsed)+p.elapsed*smooth(.61,.97,u);
  var head=b.joint(0,.111+.31*open,0,.12*idle+.17*smile,.28*sin(t*2),is("tilt")?.51*w:is("curious")?1.39*w:is("jam")?.32*w*sin(26*u):0);
  form(b,0,-.078,0,.132,.155,.101,0x785036);
  form(head,0,0,0,.176,.126,.118,0xad6e38);
  for(int s:new int[]{-1,1}){
   var lens=head.joint(s*(.079+open*.12),.009,-.124-open*.1,0,0,0);
   wheel(lens,.064,s*mech,10);
   double aperture=.043*(1+(is("hurt")?.24*w:is("tilt")?.29*w*sin(8*u):0))*(1-.95*blink)*(.91+.085*sin(t*4+s));
   m.tube(List.of(lens.at(0,0,.01),lens.at(0,0,-.028),lens.at(0,0,-.029)),
     new double[]{.067,.056,.001},10,c(0x372226));
   for(int j=0;j<12;j++){
    double th=TAU*j/12,th2=TAU*(j+1)/12;
    e.triangle(lens.at(0,0,-.031),lens.at(aperture*cos(th2),aperture*sin(th2),-.031),lens.at(aperture*cos(th),aperture*sin(th),-.031),
      lit(j<6?0xff9f22:0xffdd85,enter?smooth(.78,1,u):.96));
   }
   patch(m,lens,0,0,-.033,aperture*.46,aperture*.58,c(0x1d1521));
   patch(e,lens,-aperture*.35,aperture*.29,-.035,aperture*.21,aperture*.21,lit(0xfff9d1,1));
   m.line(lens.at(-.059*s,.039,-.025),lens.at(.078*s,.091,.012),.019,c(0xffda84));
   m.tube(List.of(head.at(s*.09,.061,0),head.at(s*.154,.141,.02),head.at(s*.184,.194,.049)),new double[]{.044,.025,.002},5,c(0xf7c46a));
   double perch=is("shoulder")?smooth(0,.40,p.elapsed):0;
   double angle=(.58+.55*sin(7*t)+.21*fast+(is("wind")?.36*w:0))*(1-sleep)*(1-perch)-.98*perch;
   var wing=b.joint(s*(.105+open*.21),.008,0,0,-s*.2,s*angle);
   for(int i=0;i<(low?4:8);i++){
    var quill=wing.joint(.069*s,.01,.012*i,0,-s*i*.062,-s*(i*.13+.11*sin(7*t-.24*i)));
    double len=(.42-.021*i)*(1-.77*sleep)*(1-.59*perch);
    V end=quill.at(len*s,0,0);
    m.tube(List.of(quill.origin,quill.at(len*.68*s,0,0),end),new double[]{.037,.028,.002},5,c(i%2==0?0xd29349:0x8e5732));
    m.line(wing.origin,end,.005,c(0xffd686));
   }
   for(int i=0;i<3;i++)m.line(b.at(s*.076,-.206,.01),b.at(s*.079+.022*(i-1),-.261,-.058),.012,c(0xe4ac61));
   if(!low)wheel(b.move(s*(.061+.12*open),-.056,.114+open*.21),.052,s*mech,8);
  }
  m.tube(List.of(head.at(0,-.037,-.119),head.at(0,-.111,-.181)),new double[]{.031,.001},5,c(0xffbc53));
  for(int j=-2;j<=2;j++){
   var plate=b.joint(.027*j,-.124,.061,.55,j*.26,0);
   m.tube(List.of(plate.origin,plate.at(0,-.047,.186),plate.at(0,-.053,.206)),new double[]{.037,.028,.002},5,c(j%2==0?0xc48740:0x7d442f));
  }
  for(int side:new int[]{-1,1}){
   m.line(b.at(side*.083,-.18,-.099),b.at(side*.083,-.019,-.099),.011,c(0xebb559));
   for(int j=0;j<3;j++)m.line(b.at(side*.093,-.064-j*.032,-.082),b.at(side*.129,-.043-j*.032,-.044),.006,c(0xe4ac61));
  }
  double q=mech/6-floor(mech/6);
  var glass=b.joint(0,-.092,-.117-open*.25,0,0,PI*smooth(.90,1,q));
  for(int s:new int[]{-1,1}){
   m.line(glass.at(-.055,.084*s,0),glass.at(.055,.084*s,0),.013,c(0xffd165));
   m.tube(List.of(glass.origin,glass.at(0,.073*s,0)),new double[]{.009,.052},8,lit(0xa6e7fa,.28));
   double fill=s>0?1-q:q;
   e.sphere(glass.at(0,.051*s,0),.028*sqrt(fill),3,6,lit(0xffc749,.93));
  }
  e.line(glass.origin,glass.at(0,-.056,0),.004,lit(0xffda73,.88));
  if(is("rewind","clock")){
   var clock=b.move(0,0,-.303);
   for(int i=0;i<12;i++){
    double r=i*PI/6;e.line(clock.at(.20*cos(r),.20*sin(r),0),clock.at(.23*cos(r),.23*sin(r),0),.008,lit(0xffec94,is("rewind")?smooth(.05,.4,p.elapsed)*(1-smooth(4.74,5,p.elapsed)):w));
   }
   double hand=is("rewind")?rewindPath()*3+PI/6*smooth(4.5,4.7,p.elapsed):t*3;
   double dial=is("rewind")?smooth(.05,.4,p.elapsed)*(1-smooth(4.74,5,p.elapsed)):w;
   e.line(clock.origin,clock.at(.17*sin(hand),.17*cos(hand),0),.007,lit(0xffd777,dial));
   if(is("rewind"))for(int i=1;i<=16;i++){
    double past=rewindPath()-.032*i;
    if(past<=0)continue;
    V ember=v(.43*sin(PI*past),.32*sin(past*PI*.5)+.058*sin(12*past+i),.074*cos(i+past*7));
    e.spark(ember,.024-.0009*i,lit(i%2==0?0xffdb79:0x97e7fd,(1-i/17d)*dial));
   }
  }
 }
}

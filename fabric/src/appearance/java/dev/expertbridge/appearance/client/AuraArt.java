package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;

/** Local Y is up. Timelines are sampled by the same renderer in the world and the wardrobe. */
final class AuraArt extends EffectBrush {
 static final double TAU=2*PI;
 static final class Motion {
  double radius=1,height=1,speed,vx,vz,jump,fall,air,landing,sneak,swim,flight,sleep,night=.55,impulse,spin,rewind=-1;
  V eye,view,flower,planet;
  boolean uneven;
  final double[] floor=new double[8];
  double ground(double x,double z){
   double u=(atan2(z,x)/TAU+1)*8;
   int i=(int)u;
   return (floor[i%8]+(floor[(i+1)%8]-floor[i%8])*(u-i))*smooth(.24,.91,hypot(x,z));
  }
  record Echo(V offset,double yaw,double head,double pitch,double arm,double leg,double alpha){}
  final List<Echo> echoes=new ArrayList<>(3);
 }
 record Contact(String clip,V point,double weight,double phase,double clock){
  double elapsed(){return clip.equals("roll")?clamp(phase-2.1,0,1.3):phase;}
  String action(){return switch(clip){
      case "nap"->"sleep";case "sniff"->"sniff";case "check"->"clock";
      case "perch"->"shoulder";case "chase"->"hunt";case "spark"->"play";case "roll"->"tumble";
      case "catch","leap"->"play";case "brush_swim"->"swim";case "watch"->"curious";default->"idle";
     };
  }
 }
 record Frame(Mesh body,Mesh light,Mesh halo,Contact contact){
  void submit(PoseStack pose,SubmitNodeCollector out){
   body.submit(pose,out.order(7),Timeline.WHITE);
   light.submit(pose,out.order(8),Timeline.WHITE,true);
   halo.submit(pose,out.order(9),Timeline.GLINT,true);
  }
  int quads(){return body.quads()+light.quads()+halo.quads();}
 }
 final Auras.Def def;
 final Motion m;
 final long seed;
 final double age,t,bg,in,exit,live,gain,glow,pair,weight;
 final String clip;
 Contact contact;
 AuraArt(Auras.Def d,long seed,double age,double bg,double exit,String rule,double pairAge,Motion m,Auras.Look look,Preferences.Quality q,boolean tiny,boolean combat){
  super(q,tiny);this.def=d;this.seed=seed;this.age=age;this.bg=bg;this.exit=clamp(exit,0,1);this.m=m;
  t=age+Geometry.rand(seed,0,4)*62;
  in=clamp(age*1000/d.in(),0,1);live=smooth(0,.12,in)*(1-smooth(.76,1,exit));
  gain=live*look.intensity()*.01*(1-.58*m.sneak)*(combat?.25:1);
  glow=look.dim()?.34:1;
  var r=CosmeticSynergyRegistry.DEFAULT.get(rule);
  boolean allowed=r!=null&&look.synergy()&&!combat&&exit<=0&&pairAge>=0&&!tiny&&r.allows(CosmeticSynergyRegistry.Priority.IDLE,q);
  pair=allowed?(pairAge*1000%r.period())/1000:0;
  clip=allowed?r.clip(seed,(long)(pairAge*1000)):"";
  weight=clip.isEmpty()?0:smooth(0,1.35,pair)*(1-smooth(5.8,7.2,pair))*(1-smooth(.05,.42,m.speed));
  if(allowed&&bg>=0)contact=new Contact("scene",ZERO,0,bg,t);
 }
 Frame sample(){
  if(gain>0)switch(def.geometry()){
   case "orbit"->orbit();
   case "lake"->lake();
   case "dial"->dial();
   case "garden"->garden();
   case "curtain"->curtains();
   default->throw new IllegalStateException(def.id());
  }
  g.deform(m,gain);light.deform(m,gain*glow);h.deform(m,gain*glow);
  return new Frame(g,light,h,contact);
 }
 static V polar(double a,double r,double y){return v(r*cos(a),y,r*sin(a));}
 static double wave(double x){return .5+.5*sin(x);}
 static double span(double x,double a,double b,double c,double d){return smooth(a,b,x)*(1-smooth(c,d,x));}
 double rand(int i,int j){return Geometry.rand(seed,i,j);}
 static final double[][] FIGURES={
  {-5,0,-3,2,-1,-1,1,1,4,0,3,2},{2,3,0,2,-1,0,0,-2,2,-3,-3,0},
  {-5,2,-3,-1,0,-2,3,-1,5,2,0,0},{0,4,1,0,0,-3,-1,0,0,4,0,0},{-4,2,-3,-1,-1,0,1,2,2,-1,4,1}};
 static final double[] TILTS={25,-40,75},RADII={.85,1.1,1.35},PERIOD={7,-11,16};
 V orbitPoint(int i,double angle,double plane,double size,double parade){
  var p=polar(angle,RADII[i]*size,0).rotX(toRadians(TILTS[i])+.08*sin(plane)).rotY(plane);
  p=v(p.x(),p.y()*(.71-.54*parade)+.06*m.speed*p.x(),p.z());
  return p.add(v(0,1.04,0));
 }
 void orbit(){
  double align=span(bg,0,3.3,4.5,6),flash=span(bg,3.35,3.91,4,4.7);
  double shrink=1-smooth(0,.79,exit);
  for(int i=0;i<3;i++){
   double size=smooth(.04+i*.12,.63+i*.13,in)*shrink;
   if(size<.001)continue;
   double plane=.09*t+rand(0,1)*TAU+.47*i;
   double angle=TAU*(age+m.spin)/PERIOD[i]+i*TAU/3+.21*rand(i,0);
   int rgb=def.palette().get(i);
   V p=orbitPoint(i,angle,plane,size,align).lerp(v((i-1)*.52,1.14,-.69),align);
   if(i==0)m.planet=p;
   int steps=tiny?14:n(28,48,72);
   V last=orbitPoint(i,angle,plane,size,align);
   for(int j=1;j<=steps;j++){
    double u=(double)j/steps;
    V next=orbitPoint(i,angle-TAU*u,plane,size,align);
    stroke(last,next,.007+.005*(1-u),color(mix(rgb,0x5577ca,.38),(.34+.5*pow(1-u,6))*(1-.74*align)*size));last=next;
   }
   double r=(i==1?.115:i==0?.096:.085)*sqrt(size);
   if(i==2){light.sphere(p,r*1.09,5,9,color(0xffe6a1,.66));h.halo(p,r*4.8,color(0xffc493,.71));}
   g.sphere(p,r,n(4,6,9),n(7,11,16),color(i==2?mix(0xffaf54,0xfffcf4,wave(4*t)):rgb,1));
   if(!tiny){
    h.halo(p,r*(i==2?3.5:2.1),color(rgb,.36+flash*.35));
    for(int j=0;j<(i==0?4:i==1?2:5);j++){
     double lat=i==0?-.63+j*.38:0,rr=i==1?r*(1.3+.32*j):r*(1.05+.08*sin(t*4+j))*sqrt(1-lat*lat);
     V prev=null;int seg=low?12:25;
     for(int k=0;k<=seg;k++){
      double a=k*TAU/seg+t*.6+j;
      V at=polar(a,rr,r*lat).rotX(i==1?.58+.12*sin(t):i==0?.3:j*.67).rotZ(i==1?-.42:i==0?-.4:j+t*.33).add(p);
      if(k>0&&(i!=0||sin(a*3-t*2+j)>.03))stroke(prev,at,i==1?.012:.006,color(i==2?0xffe6ad:0xe8f7ff,.72));prev=at;
     }
    }
    if(i<2&&!low){
     V moon=p.add(polar(t*(i==0?2:-2.7),.24*size,0).rotX(.55)).lerp(v((i==0?-.26:.26),1.14,-.69),align);
     g.sphere(moon,.032*size,4,7,color(0xcfdcff,1));
    }
   }
  }
  star(v(0,1.04,0),.18,0xedf6ff,span(in,0,.14,.21,.46)+smooth(.52,.81,exit));
  if(flash>0){
   star(v((bg-3.98)*1.6,1.14,-.81),.092,0xffffff,flash);
   stroke(v(-.83,1.14,-.67),v(.83,1.14,-.67),.008,color(0xffe8a9,flash*.88));
  }
  int cycle=(int)(t/12);double step=t%12;
  double form=span(step,2,3.6,7,9)*(1-align)*smooth(.55,1,in)*shrink;
  double[] shape=FIGURES[Math.floorMod(seed+cycle,5)];
  V prev=null;
  for(int i=0;i<6;i++){
   V p=polar(i*TAU/6+t*.36,1.13,.97+.72*sin(i*2.7+t*.52));
   V target=v(shape[i*2]*.176,.99+shape[i*2+1]*.156,-.92+.19*cos(i)).rotY(cycle*1.72+.12*step);
   p=p.lerp(target,form).lerp(v(0,1,0),1-shrink*smooth(.28,.99,in));
   star(p,.039+.027*form,0xe6faff,(.79+.2*wave(t*3+i))*(1-.82*align));
   double link=span(step,3.35+i*.19,3.72+i*.19,6.6,7.34)*form;
   if(link>.01&&prev!=null)stroke(prev,prev.lerp(p,link),.009,color(0xcbeaff,.9*link));
   prev=p;
  }
  for(int i=0;i<n(4,18,32);i++)g.spark(polar(rand(i,5)*TAU+t*.14,(.73+.72*rand(i,6))*shrink*smooth(.35,.91,in),.2+1.86*rand(i,7)),.012+.011*wave(i+t*2),color(0xcfe8ff,.8));
 }
 double rim(double a){return .91+.071*sin(5*a+2*t)+.06*cos(3*a-t)+.043*sin(8*a+t);}
 void lake(){
  double inhale=span(bg,0,1.44,1.55,3),rise=span(bg,1.5,3.1,3.6,6),splash=span(bg,2.95,3.5,4.2,5.6);
  double size=(.07+.93*smooth(.03,.61,in))*(1-.96*smooth(.28,.92,exit))*(1-.36*inhale+.12*rise-.28*m.air-.29*m.swim);
  int rings=tiny?2:n(3,6,9),sides=tiny?14:n(24,44,64);
  V[] before=new V[sides],after=new V[sides];Arrays.fill(before,v(0,.085,0));
  for(int j=1;j<=rings;j++){
   double u=(double)j/rings;
   for(int i=0;i<sides;i++){
    double a=TAU*i/sides,r=u*rim(a)*size;
    double y=.028+.065*(1-u*u)+(.014+.044*m.landing+.025*splash)*sin(20*u-6*t+sin(4*a))+.019*cos(6*a-2*t+u*5);
    after[i]=polar(a,r,max(.018,y)*size+.10*m.air*(1-u));
   }
   for(int i=0;i<sides;i++){
    int k=(i+1)%sides;
    int c=mix(0x030305,j==rings?0x403a48:0x24212b,pow(wave(u*18-4*t+.7*sin(i*.57+t)),3)*.74+.11);
    g.quad(before[i],after[i],after[k],before[k],color(c,1));
    if(j==rings)stroke(after[i],after[k],.014*size,color(0x403a48,.9));
   }
   var tmp=before;before=after;after=tmp;
  }
  for(int i=0;i<n(1,3,5);i++){
   double cycle=(t*.66+i*.21)%1;
   var center=polar(TAU*i/6,.56*size,.116*size);
   V prev=null;
   for(int j=0;j<=18;j++){var p=center.add(polar(TAU*j/18,.29*cycle*size,.014*sin(t*4+j*.65)));
    if(prev!=null)stroke(prev,p,.011,color(0x625e68,.42*sin(PI*cycle)));prev=p;}
  }
  int count=tiny?3:n(3,5,9),segments=tiny?5:n(8,16,24);
  for(int i=0;i<count;i++){
   double age=t*.113+i*.31,u=age%1,birth=span(u,0,.14,.83,1);
   double a=TAU*i/count+.43*sin(i+floor(age)*4)+.26*sin(t*.71+i);
   double len=(.57+.56*rand(i,2))*(i>=6?.46:1)*birth*smooth(.18+.05*i,.55+.05*i,in)*(1-smooth(.03,.64,exit))*
    (1-.93*inhale+.4*rise)*(1-.68*m.sneak-.44*m.sleep);
   if(len<.01)continue;
   V base=polar(a,.67*size,.059);
   var chain=new ArrayList<V>(segments+1);double[] widths=new double[segments+1];
   for(int k=0;k<=segments;k++){
    double s=(double)k/segments,f=t*1.63+i*2.7-s*4.8;
    var at=base.add(polar(a+.8*sin(f),len*s*(.32+.17*sin(f+.6)+.047*(i%3)),len*s*(.95+.13*cos(f))))
     .add(v(-m.vx,0,-m.vz).mul(s*s*(.26+.26*m.swim)));
    widths[k]=(.105+.039*rand(i,4))*pow(1-s,.86)*min(1,len*3)+.004;
    if(k>0&&!tiny)stroke(chain.getLast().add(polar(a+1.1,widths[k-1],0)),at.add(polar(a+1.1,widths[k],0)),.005,color(0x8c8394,.42+.48*wave(f)));
    chain.add(at);
   }
   g.tube(chain,widths,low?5:8,color(mix(0x100e14,0x211c26,m.night),1));
   if(!low&&i<6){double p=(t*.76+i*.41)%1;g.sphere(chain.getLast().add(polar(a,.12*p,(.14+.23*splash)*p*(2-2*p))),.034*sin(PI*p),4,6,color(0x24212b,1));}
  }
  for(int i=0;i<n(3,10,20);i++){
   double f=(t*(.39+rand(i,2)*.26)+rand(i,0))%1;
   V p=polar(i*2.4+t*.14,(.68+.46*sin(f*PI))*size,.03+sin(PI*f)*(.16+.27*rand(i,5)+splash*.5)*size);
   g.sphere(p,.014+.028*rand(i,3),3,5,color(0x19161e,1));
  }
  if(weight>0){
   double across=smooth(2,4.6,pair),sink=clip.equals("rest")?1:span(pair,1.2,2,4.5,5.3);
   V path=v(clip.equals("rest")?.52:.65-1.30*across,.56-sink*(clip.equals("rest")?.484:.88),-.49-.16*sin(PI*across));
   contact=new Contact(clip,path,weight,pair,t);
   // A narrow wake lets the viewer follow the shard while it is under the ink.
   if(sink>.01)for(int j=0;j<2;j++){
    double u=(pair*1.35+j*.5)%1;
    V center=v(path.x()+(clip.equals("rest")?0:.15*u),.128,path.z());
    V prev=null;
    for(int k=0;k<=20;k++){
     double a=k*TAU/20;
     V point=center.add(polar(a,.086+.182*u,.012*sin(a*3+pair*4)));
     if(prev!=null)stroke(prev,point,.013-.007*u,color(0xb7afcf,.89*weight*sink*sin(PI*u)));
     prev=point;
    }
   }
  }
 }
 static double localTime(double time,double phase){
  if(phase<0||phase>=10)return time;
  double start=time-phase;
  if(phase<2)return start+phase+.5*phase*phase;
  if(phase<3)return start+4;
  if(phase<7)return start+7-phase;
  return start+(phase-7)+7*smooth(7,10,phase);
 }
 static final String[] ROMAN={"XII","I","II","III","IV","V","VI","VII","VIII","IX","X","XI"};
 void dial(){
  double time=localTime(t,bg);
  if(contact!=null)contact=new Contact("scene",ZERO,0,bg,time);
  if(m.rewind>=0)time-=5*span(m.rewind,0,3.6,3.6,5);
  double assemble=span(bg,7,8.35,8.92,10),size=smooth(0,.5,in)*(1-smooth(.5,.94,exit));
  double phase=time+m.spin*.31,arm=time*.7+TAU*smooth(.37,1,in);
  double axis=.052+.046*m.air;
  int brass=0xecc17f;
  for(int i=0;i<60;i++){
   double a=i*TAU/60-PI*.5;
   if(i%5!=0&&low)continue;
   V p=polar(a,.98*size,axis);
   stroke(p,polar(a,(i%5==0?.86:.926)*size,axis),i%5==0?.016:.007,color(0xffdf9f,.93));
   if(i%5==0&&!tiny){
    String mark=ROMAN[i/5];
    for(int k=0;k<mark.length();k++){
     V center=polar(a,.771*size,axis).add(polar(a+PI/2,(k-(mark.length()-1)*.5)*.064*size,0));
     char c=mark.charAt(k);
     for(int s=-1;s<=1;s+=2){
      var side=polar(a+PI/2,c=='I'?0:.026*s*size,0);var dir=polar(a,.055*size,0);
      stroke(center.add(dir).add(side),center.sub(dir).sub(c=='V'?ZERO:side),.008,color(0xffe6bd,1));if(c=='I')break;
     }
    }
   }
   for(int k=0;k<n(1,2,2);k++){
    double r=(1.03+.09*k+.045*m.landing)*size;
    stroke(polar(a,r,axis+.015*k),polar(a+TAU/(low?12:60),r,axis+.015*k),.009,color(k==0?brass:0xfff0cb,.67+.25*sin(3*a-time)));
   }
  }
  for(int i=0;i<2;i++){
   double a=arm*(i==0?1:.19);
   stroke(polar(a,-.13,axis),polar(a,(i==0?.87:.5)*size,axis),.018,color(0xffefc6,.98));
  }
  int parts=n(3,4,6);
  for(int i=0;i<parts;i++){
   double join=max(assemble,smooth(.73,.97,wave(time*.8)));
   double a=i*TAU/parts+phase*.18;
   V center=polar(a,.92+.16*sin(a*3+time)* (1-join),.90+.40*sin(time*.78+i*1.8)*(1-join));
   double scale=smooth(.19+.05*i,.65+.05*i,in)*(1-smooth(.08,.72,exit));
   V at=center.lerp(polar(a,.66,.85),join).mul(scale);double yaw=PI/2-a,rot=(1-join)*sin(time+i)*.37;
   double span=(.39+.067*(i%3)+.25*join)*scale;
   V[] prev=null;
   int cuts=tiny?4:12;
   for(int j=0;j<=cuts;j++){
    double u=(j/(double)cuts-.5)*span,depth=.032*scale;
    V pos=at.add(v(u,-u*u*.86*(1-join),0).rotZ(rot).rotY(yaw));
    V up=v(0,.068*scale,0).rotZ(rot-1.6*u*(1-join)).rotY(yaw);
    V front=v(0,0,depth).rotY(yaw);
    V[] edge={pos.add(up).add(front),pos.sub(up).add(front),pos.sub(up).sub(front),pos.add(up).sub(front)};
    if(prev!=null){
     for(int k=0;k<4;k++)g.quad(prev[k],edge[k],edge[(k+1)%4],prev[(k+1)%4],color(k==3?0xffd692:k==1?0x80502e:0xbe8244,1));
     for(int k=0;k<4;k++)stroke(prev[k],edge[k],.009,color(k%2==0?0xffe6a8:0xffbb60,.99));
    }else g.quad(edge[0],edge[1],edge[2],edge[3],color(brass,1));
    if(j==cuts)g.quad(edge[3],edge[2],edge[1],edge[0],color(brass,1));
    for(int face=0;face<2;face++){
     V p=pos.add(front.mul(face==0?1.13:-1.13));
     stroke(p.add(up.mul(.67)),p.sub(up.mul(j%3==0?.71:-.08)),j%3==0?.009:.004,color(0xffedb5,1));
    }
    prev=edge;
   }
   if(i<n(1,2,3)&&!tiny){
    V axle=at.add(v(0,-.15,0));
    CinematicArt.gear(layer,axle,.122*scale,.018,1,yaw,phase*(i%2==0?1:-1),10,brass);
    stroke(axle,axle.add(v(.14*scale,0,.03).rotZ(arm*2).rotY(yaw)),.009,color(0xfff1d6,1));
   }
   if(i==0&&weight>0&&bg<0)contact=new Contact(clip,at.add(v(0,.24,0)),weight,pair,time);
  }
  for(int i=0;i<n(8,20,40);i++){
   double u=phase*.18+.21*sin(phase*1.54+i%3)+rand(i,8),p=u-floor(u);
   V point=polar(p*TAU+i*2.1,1.04+.16*sin(phase+i),.08+p*1.53);
   double scatter=smooth(.12,.6,exit);
   point=point.lerp(polar(i*2.4,.94,.06),1-smooth(.05,.81,in)).add(randomVec(seed,i).mul(scatter*.22));
   star(point,.019+.022*scatter,0xffd18c,.94);
  }
  for(var echo:m.echoes){
   var p=echo.offset();int c=color(0xffdb94,echo.alpha());
   g.box(p.add(v(0,1.12,0)),v(.23,.36,.115),v(0,echo.yaw(),0),c);
   g.box(p.add(v(0,1.73,0)),v(.235,.235,.235),v(echo.pitch(),echo.head(),0),c);
   for(int side:new int[]{-1,1}){
    for(int j=0;j<2;j++){
     double theta=side*(j==0?echo.arm():echo.leg());
     V root=v(side*(j==0?.35:.12),j==0?1.39:.75,0).rotY(echo.yaw());
     V limb=v(0,-.32,0).rotX(theta).rotY(echo.yaw());
     g.box(p.add(root).add(limb),v(.092,.34,.092),v(theta,echo.yaw(),0),c);
    }
   }
  }
 }
 static final int[] BLOOMS={0xffa4c9,0xfff1de,0xc3a0fc,0x88bcff};
 void butterfly(V p,double a,double fold,int index){
  double flap=.18+1.05*wave(t*23+index*3.1)*(1-fold)+1.08*fold;
  g.box(p,v(.013,.012,.066),v(0,-a,.14),color(0x513345,1));
  for(int s=-1;s<=1;s+=2)for(int j=0;j<2;j++){
   V root=p.add(polar(a+PI/2,j==0?.02:-.035,0));
   blade(root,a+(s<0?PI:0)+s*(j==0?.21:-.49),j==0?.173:.123,j==0?.082:.059,flap,.075,index==0?0xffbb75:index==1?0x92e4ff:0xf68fce,.96);
  }
  h.halo(p,.14,color(0xffcc88,.31));
 }
 void garden(){
  double bloom=span(bg,0,2,6,8),grand=span(bg,2,4,6,8),vortex=span(bg,3.8,5.4,6.1,8);
  double lift=1-smooth(.2,.8,exit);
  int count=n(4,8,12),flies=n(0,1,3);
  V[] tops=new V[count];double[] flowering=new double[count];
  for(int i=0;i<count;i++){
   int kind=Math.floorMod(seed+i,4);double phi=TAU*i/count+rand(i,0)*.24;
   double phase=(t+8d*i/count)%8;
   double emerge=smooth(i*.017,.43+i*.017,in);
   double growth=emerge*(1-(1-span(phase,0,1.51,7,8))*(1-bloom)*smooth(.9,1,in))*lift;
   double open=smooth(.4,.99,in)*max(bloom,span(phase,1.46,3.49,5.58,7))*(1-.89*m.sleep-.67*m.swim);
   double height=(.32+.37*rand(i,5))*(kind==2?1.26:1)*growth*(1-.24*m.speed-.41*m.flight);
   V root=polar(phi,.69+.39*rand(i,1),.027);
   if(!tiny)for(int leaf=0;leaf<3;leaf++){
    blade(root,phi+leaf*2.1,.19*growth,.061*growth,.17+.18*wave(i*3+t+leaf),.16,leaf==0?0x61aa79:0x84cd88,.95);
   }
   V tip=root.add(polar(phi+.42*sin(t+i),height*(.18+.17*sin(i+t*2)+.18*m.landing),height));
   V mid=root.lerp(tip,.46).add(polar(phi+1.24,.088*growth,.013));
   if(kind==2)tip=tip.add(polar(phi,.081*growth,-.074*growth));
   tops[i]=tip;flowering[i]=open*growth;
   if(in<.44)g.sphere(root,.032*(1-emerge),3,5,color(0xe3b983,1));
   if(growth<.01)continue;
   List<V> stem=new ArrayList<>();int steps=low?3:6;double[] widths=new double[steps+1];
   for(int k=0;k<=steps;k++){
    double u=(double)k/steps;
    V pos=ArrivalTimeline.bezier(root,mid,tip.add(polar(phi,-.105*growth,kind==2?.21*growth:0)),tip,u);
    stem.add(pos);widths[k]=(.021-.009*u)*growth;
    if(k==1||k==steps-1)blade(pos,phi+(k==1?1.1:-1.4),(.19+.024*kind)*growth,(.067+.008*kind)*growth,.43+.28*sin(t*2+i+k),.22,k==1?0x4ea682:0x84cd88,.97);
   }
   g.tube(stem,widths,low?3:5,color(0x61aa79,1));
   int petals=kind==1?6:5;
   double length=(kind==1?.243:kind==3?.139:.185)*growth;
   double release=max(span(phase,5.5,6.94,7,7.2)*(1-bloom),smooth(0,.63,exit));
   for(int j=0;j<petals;j++){
    double a=phi+j*TAU/petals;
    double detach=smooth(.076*j,.65+.076*j,release);
    V at=tip.add(polar(a,detach*.28,detach*(.35+.09*sin(i+j))));
    double tilt=kind==2?-1.31+.8*open:1.28-open*(kind==1?.93:1.15);
    blade(at,a+detach,length,(kind==1?.039:kind==2?.052:.068)*growth,tilt+.8*detach,.13+.047*kind,BLOOMS[kind],1-detach*.93);
   }
   g.sphere(tip,.042*growth,3,6,color(0xffc963,1));
  }
  if(grand>.001)for(int i=0;i<12;i++)
   ArrivalCinematics.flowerPetal(g,light,v(0,.046,0),i*TAU/12,grand*(1.13+.22*(i%2)),grand*.29,
     smooth(3.64+i*.09,5.55+i*.04,bg),-.12,.15*sin(t+i),i%2==0?0xff94be:0xffe6ce,grand*.94,low?4:9);
  for(int i=0;i<n(8,20,40);i++){
   double u=(rand(i,2)+t*.235)%1,a=TAU*rand(i,0)+u*(2.61+vortex*2)+.2*sin(t+i);
   V p=polar(a,.82+.26*sin(u*PI+i*3),.08+u*(1.66+.48*vortex));
   double scale=sin(PI*u)*smooth(.26,.86,in)*(1+.57*vortex);
   blade(p,a+t+i,.112*scale,.047*scale,sin(t*3+i),.19,BLOOMS[i%4],.94*scale);
  }
  for(int i=0;i<n(0,8,20);i++)star(polar(i*2.412+t*.2,1.11,.12+wave(t*.93+i)),.019,0xffec96,in*.82);
  V caught=tops[0];
  for(int i=0;i<flies;i++){
   double beat=(t+i*2.66)/4;int k=(int)floor(beat);double f=beat-k;
   int j=Math.floorMod(i*4-2*k+count/2,count),next=(j+count-2)%count;
   V base=tops[j].lerp(tops[next],smooth(.34,.95,f));
   double rest=(1-smooth(.16,.42,f)+smooth(.84,1,f))*flowering[f<.5?j:next];
   rest=max(m.sleep,rest)*(1-vortex)*(1-exit);
   V p=base.lerp(polar(i*2.13+t*1.14,1.05,1.14+.24*sin(t*3+i)+.54*vortex),1-rest).add(v(0,.08+.26*exit,0));
   if(i==0&&m.flower!=null&&bg<0){double perch=span(f,0,.32,.63,1);p=p.lerp(m.flower.add(v(0,.045,0)),perch);rest=perch;}
   if(i==0)caught=p;
   if(in>.35)butterfly(p.mul(smooth(.35,.68,in)),t+i,rest,i);
  }
  if(weight>0&&bg<0){
   // Pick a bloom that is fully open at the sniff, and keep it for the whole approach.
   int flower=Math.floorMod((int)round((4.4-(t-pair+2.6))*count/8),count);
   V target=tops[flower].mul(1.36);
   if(clip.equals("chase"))target=caught.mul(.85);
   if(clip.equals("nap"))target=polar(.34,.67,.21);
   contact=new Contact(clip,target,weight,pair,t);
  }
  if(bg>=0&&contact!=null)contact=new Contact("watch",v(.88,.22,.35),bloom,bg,t);
 }
 int spectrum(double s){
  var p=def.palette();double x=4*wave(s);int i=min(3,(int)x);
  return mix(p.get(i),p.get(i+1),x-i);
 }
 V curtain(int i,double u,double storm,double crown){
  double cycle=t*TAU/(6+4*(i%3)),a=u*4.86+i*2.18+cycle*.47;
  double fold=sin(u*24+cycle*2+i)*.091+sin(u*51-cycle)*.046;
  double r=(1.03+.16*sin(a*2+cycle)+fold+.06*(i%3))*(1-.31*crown);
  double y=.14+(i%3)*.466+.21*sin(a*1.72+cycle)+.075*sin(4*a+t*.71)+.3*storm;
  double raise=crown*(i==0?.32:i==1?.68:1);
  y=max(.077,y)*(1-raise)+raise*(1.76+.18*sin(3*a+cycle));
  return polar(a,r,.032+(y-.032)*smooth(.09,.84,in)*(1-smooth(.38,.93,exit)));
 }
 void curtains(){
  double storm=span(bg,0,5,9,12),crown=span(bg,4,6.7,8.85,12);
  double intensity=(1.05+.14*m.night)*(.89+.21*storm);
  int steps=tiny?14:n(24,48,96);
  double opening=smooth(.08,.99,in)*(1-smooth(0,.72,exit));
  int count=n(2,4,6);
  double path=pair/7.2;
  for(int i=0;i<count;i++){
   V base=null,below=null,top=null;int last=0;double prev=0;
   for(int j=0;j<=steps;j++){
    double u=(double)j/steps;
    V p=curtain(i,u,storm,crown);
    double echo=i==1?weight*exp(-110*pow(u-path,2)):0;
    double streak=wave(u*151+cos(u*39+t)+t*.86);
    double amp=.18+.82*pow(sin(u*PI),.61);
    double height=(i>2?.19:.48+.24*wave(u*17+t*.91+i)+.15*streak)*amp;
    V rise=polar(u*5+i*2.2+t*.27,.15*height,.024+height*opening*(1+.29*storm+.42*echo));
    V edge=p.add(rise.mul(.19)),peak=p.add(rise);
    int rgb=spectrum(i+.61*t+u*5.31+echo*.93+storm*2);
    rgb=mix(rgb,(rgb&255)>(rgb>>8&255)?0x8970ff:0x28ffd3,.26);
    if(i>2)rgb=mix(rgb,0xc1fffd,.28);
    double a=(.48+.38*streak+.20*echo)*intensity*pow(sin(PI*u),.6)*(i>2?.73:1)*(m.eye==null?1:.52);
    if(m.view!=null)a*=.86+.14*abs(m.view.dot(p.norm()));
    if(j>0){
     ribbon(base,p,edge,below,color(last,.87*prev),color(rgb,.87*a),color(rgb,.64*a),color(last,.64*prev));
     ribbon(below,edge,peak,top,color(last,.64*prev),color(rgb,.64*a),color(rgb,0),color(last,0));
     V ridge=v(0,.023,0);
     V foot=v(0,-.092*opening,0);
     ribbon(base.add(foot),p.add(foot),p,base,color(last,0),color(rgb,0),color(rgb,a*.8),color(last,prev*.8));
     light.quad(base,p,p.add(ridge),base.add(ridge),color(rgb,a*.96));
     colors[0]=color(last,prev*.44);colors[1]=color(rgb,a*.44);
     colors[2]=color(rgb,a*.11);colors[3]=color(last,prev*.11);
     light.quadColors(base,p,edge,below,UV,colors);
     if(!low&&j%6==0)h.halo(p,.148,color(rgb,a*.22));
     if(!low&&j%3==0)ribbon(p,p.add(v(.01,0,.006)),peak.add(v(.01,0,.006)),peak,color(rgb,.44*a),color(rgb,.44*a),color(rgb,0),color(rgb,0));
    }
    prev=a;last=rgb;base=p;below=edge;top=peak;
   }
  }
  for(int i=0;i<n(0,8,20);i++){
   V point=curtain(i%3,(rand(i,6)+t*.088)%1,storm,crown).add(v(0,.42*wave(t*2+i)*opening,0));
   star(point,.027,spectrum(i+t),.75);
  }
  if(weight>0||contact!=null){
   double u=bg>=0?.5+.41*sin(t):path;
   V point=curtain(1,u,storm,crown).add(v(0,.22+.088*sin(t*4),0));
   if(clip.equals("spark"))star(point.add(v(.19,.084,0)),.066,0xbafcff,.97);
   contact=new Contact(bg>=0?"surf":clip,point,bg>=0?storm:weight,pair,t);
  }
 }
}

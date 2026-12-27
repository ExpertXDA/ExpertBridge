package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.minecraft.world.entity.player.PlayerSkin;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.AuraArt.*;
import static dev.expertbridge.appearance.client.TrailPath.*;

final class TrailArt extends EffectBrush {
 AuraArt.Contact touch;
 HoloWorld.Node link;
 final Mesh skin=new Mesh();
 final PlayerSkin texture;
 final TrailPath path;
 final Trails.Def d;
 final V origin;
 final double t,phase,bg,clock,night;
 final int start,count;
 final TrailEvent event;
 final boolean finale,syn;
 static final int GOLD=0xffd18b,PEARL=0xfff5dc;
 final static int[] SPECTRUM={0x58eac5,0x88bfff,0xbd92ff,0xef9ae2};
 final static int[] FLOWERS={0xf293bb,0xfff5df,0x9d91ef,0x76bfff};
 TrailArt(TrailEvent e,TrailPath path,PlayerSkin skin,V origin,double time,double phase,double bg,
          double night,Preferences.Quality q,boolean tiny){
  super(q,tiny);this.event=e;this.path=path;d=path.d;texture=skin;this.origin=origin;t=time;
  this.phase=phase;this.bg=bg;this.night=night;
  finale=phase>=0&&!path.reverse;
  clock=path.freeze>=0?path.freeze:t;
  syn=e.look().synergy()&&!e.combat()&&CosmeticSynergyRegistry.DEFAULT.interaction(e.type(),e.aura())!=null;
  count=min(path.size,tiny&&!d.ribbon()?2:d.limit(q));start=path.size-count;
 }
 double noise(int id,int salt){return Geometry.rand(event.seed(),id,salt);}
 Knot knot(int i){return path.get(start+clamp(i,0,count-1));}
 double age(Knot k){return max(0,clock-k.born());}
 V local(Knot k){return k.at().sub(origin);}
 double order(int i){return i/(double)max(1,count-1);}
 void sample(AuraArt.Motion view,double fade,V planet){
  if(count==0)return;
  if(d.ribbon())weave(planet);
  else for(int i=0;i<count;i++){
   Knot k=knot(i);if(age(k)>=k.life())continue;
   switch(d.shape()){
    case ECHO->echo(k,local(k),age(k),order(i));
    case BLOOM->bloom(k,local(k),age(k),order(i));
    case MOON->moon(k,local(k),age(k),order(i));
    default->throw new IllegalStateException();
   }
  }
  if(finale&&d.shape()==Trails.Shape.MOON){
   double f=span(phase,2.83,3.67,4,5);
   V center=v(0,.1+.54*f,0);
   crescent(center,.57*f,.9*f,true);
   for(int i=0;i<n(6,14,32);i++){
    double u=smooth(3.52+.41*noise(i,2),5,phase);
    star(center.add(polar(i*2.4,u*(.45+noise(i,0)),1.14*sin(u*PI)-u*.44)),.036,0xbbeaff,sin(PI*u));
   }
  }
  if(touch!=null&&touch.weight()>.01){
   V p=touch.point();
   double u=touch.phase(),w=touch.weight();
   if(touch.clip().equals("catch")){
    for(int j=0;j<2;j++){
     double r=(u*1.52+j*.5)%1;
     g.ring(v(p.x(),p.y()-.14*wave(u)+.054,p.z()),.24*r,.014,360,16,color(0xe4fdff,sin(r*PI)*w));
    }
   }else if(touch.clip().equals("brush_swim")){
    for(int j=0;j<7;j++){
     double r=(u*1.8+j*.14)%1;
     g.spark(p.add(polar(j,.19*r,.19*sin(r*PI))),.032,color(0x26192f,w*sin(PI*r)));
    }
   }else if(touch.clip().equals("chase"))blade(p,u*3,.17,.054,.23,.26,FLOWERS[0],w);
   else if(d.shape()==Trails.Shape.COSMOS){
    for(int j=0;j<7;j++)star(p.add(polar(u*4+j,.23,.17*sin(u*2+j))),.034,PEARL,w);
   }
  }
  double a=fade*event.look().intensity()*.01*(event.combat()?.29:1);
  if(path.reverse)a*=1-smooth(8.3,10,bg);
  if(finale)a*=1-smooth(d.duration()*.001-.52,d.duration()*.001,phase);
  skin.deform(view,a);g.deform(view,a);a*=event.look().dim()?.32:1;light.deform(view,a);h.deform(view,a);
 }
 int quads(){return skin.quads()+g.quads()+light.quads()+h.quads();}
 void submit(PoseStack pose,SubmitNodeCollector out){
  skin.submit(pose,out.order(4),texture.body().texturePath());
  g.submit(pose,out.order(5),Timeline.WHITE);
  light.submit(pose,out.order(6),Timeline.WHITE,true);
  h.submit(pose,out.order(9),Timeline.GLINT,true);
 }
 void echo(Knot k,V pos,double age,double order){
  double a=age;
  if(link!=null&&link.e.kind()==Holograms.Kind.IMPOSSIBLE_WINDOW&&k.at().sub(link.pt()).len()<4)
   pos=pos.add(v(.058*sin(5*t+k.id()),.026*cos(3*t+k.id()),0));
  if(finale){
   a=age+(.74-age)*smooth(0,.8,phase)+.75*smooth(.8,2,phase)+1.48*smooth(2+.62*order,3.48+.42*order,phase);
  }else if(path.reverse)a=age*(1-smooth(0,7.9,bg))+.4*smooth(0,7.9,bg);
  double opacity=span(a,0,.2,2.29,3);
  double crack=smooth(.8,1.49,a),burst=smooth(1.49,2.33,a);
  if(!event.combat()&&event.look().echoes()&&!tiny&&a<2.34){
   var faces=BodyMesh.surfaces(texture,0,new BodyMesh.Pose(k.pose()));
   int j=0;
   for(var face:faces){
    int id=k.id()*157+j++;
    V mid=face.center(),p=pos.add(mid);
    double delay=noise(id,0)*.23;
    double u=smooth(1.45+delay,2.32,a);
    if(u<.001){
     BodyMesh.skin(skin,face,.38*opacity,0xffcd6f,pos,0);
     BodyMesh.colored(g,face,mix(0xdda14d,PEARL,.37*crack),.29*opacity,pos);
    }else if(j<=n(8,24,40)){
     V shift=polar(noise(id,1)*Math.TAU,u*(.15+.34*noise(id,3)),.43*u-.68*u*u);
     BodyMesh.extrude(skin,g,face,pos.add(shift),v(u*3,u*noise(id,2)*8,u),1-u,.51*(1-u),GOLD);
    }
    if(u<.01){
     V b=face.vertices()[0].add(pos),c=face.vertices()[1].add(pos);
     stroke(b,c,.006,color(PEARL,.57*opacity));
     if(crack>0&&j%2==0){
      V f=b.lerp(c,.36),z=p.lerp(c,.19),end=face.vertices()[2].add(pos);
      stroke(f,f.lerp(p,crack),.008,color(GOLD,crack*.9));
      stroke(p,z.lerp(end,crack),.005,color(PEARL,crack*.82));
     }
    }
   }
  }
  double sand=smooth(1.83,2.6,a);
  int grains=tiny||event.combat()||!event.look().echoes()?5:n(0,12,25);
  for(int j=0;j<grains;j++){
   int id=k.id()*31+j;
   double f=noise(id,0),u=noise(id,3);
   V at=pos.add(polar(id*2.4+t*.23,.25+.45*burst*u,.09+1.8*f*(1-sand)+.14*wave(t+j)));
   double alpha=opacity;
   if(finale){
    double travel=smooth(2.53+order*.48+.23*u,3.96,phase);
    at=at.lerp(v(0,.33,0),travel).add(v(0,sin(PI*travel)*(.33+f),0));
    alpha=max(alpha,sin(PI*travel));
   }
   if(link!=null&&link.e.kind()==Holograms.Kind.CHRONOSPHERE&&sand>0&&k.at().sub(link.pt()).len()<3.9){
    V target=link.pt().sub(origin).add(polar(t*3+u,1.28,.26*sin(t+j)));
    if(HoloWorld.clearSegment(link,k.at(),origin.add(target)))at=at.lerp(target,sand);
   }
   star(at,.025+.027*u,GOLD,alpha*(.44+.53*wave(6*t+j)));
  }
 }
 void bloom(Knot k,V p,double age,double order){
  double crest=finale?span(phase-.94*order,.7,1.48,2.23,3.56):0;
  double spring=syn?span(bg,0,2,4,6):0;
  double a=finale?age+(2.4-age)*smooth(0,.9,phase)+3.6*smooth(2.92,5,phase):age;
  double life=span(a,0,.32,4.83,6)*(k.wet()?.53:1);
  double growth=smooth(.15,1.35,a)*(1-smooth(4.2,5.9,a)),open=smooth(1.1,2,a)*(1-smooth(3.56,4.96,a));
  if(tiny){g.spark(p.add(v(0,.135,0)),.115,color(FLOWERS[k.id()%4],life));return;}
  if(!k.air()){
   int flowers=n(1,2,4);
   for(int i=0;i<flowers;i++){
    int id=k.id()*7+i,rgb=FLOWERS[id%4];
    double z=i==0?0:k.radius()*.69,scale=(i==0?1:.63+.22*noise(id,4))*growth*(1+.37*crest+.19*spring);
    V root=p.add(polar(id*2.4,z,0));
    if(i==0){
     double seedLight=life*(1-smooth(.64,1.92,a));
     star(root.add(v(0,.041,0)),.057,0xffdb87,seedLight);
     h.halo(root,.33,color(0xc3eb88,.68*seedLight));
     for(int j=0;j<4;j++)blade(root,id+j*PI/2,.165*life,.048,.29,.12,0x68b865,life);
    }
    V top=root.add(polar(t*.89+id,.037*scale,(.281+.147*noise(id,0))*scale));
    if(link!=null&&link.e.kind()==Holograms.Kind.CLOUD_GARDEN&&k.at().sub(link.pt()).len()<3.6)top=top.add(v(.073*sin(1.9*link.time(System.nanoTime())),0,0));
    V middle=root.lerp(top,.57).add(polar(id,.032*scale,0));
    stroke(root,middle,.011*scale,color(0x4a9459,life));stroke(middle,top,.009*scale,color(0x8ccf68,life));
    if(scale>.03){
     for(int j=0;j<2;j++)blade(middle,j*PI+id,.118*scale,.041*scale,.42+.22*sin(j+t),.16,0x86d591,life);
     int lobes=switch(id%4){case 1->6;case 2->4;default->5;};
     for(int j=0;j<lobes;j++){
      double angle=Math.TAU*j/lobes+id;
      double tilt=1.17-open*(id%4==2?2.19:.98)+.13*sin(t*3+id+j);
      blade(top,angle,(id%4==1?.15:id%4==3?.102:.129)*scale,.046*scale,tilt,id%4==2?.36:-.21,rgb,life);
     }
    }
    g.spark(top,.045*(.6+.61*growth),color(0xffda82,life));h.halo(top,.23,color(rgb,life*(.29+.52*crest+.39*spring)));
   }
  }
  int petals=n(2,6,12);
  for(int j=0;j<petals;j++){
   int id=k.id()*37+j;
   double u=k.air()?clamp(a/k.life()+.1*noise(id,2),0,1):clamp((a-3.45-.59*noise(id,1))/1.92,0,1);
   if(u<=0||u>=1)continue;
   V z=p.add(polar(id*2.4+u*1.57,(u+(k.air()?.24:0))*(.23+.63*noise(id,0)),(k.air()?.08:.29)+.32*sin(PI*u)-u*u*(k.air()?.8:.28)));
   blade(z,id-u*3,k.air()?.177:.121,k.air()?.063:.044,sin(7*u+id),.24,FLOWERS[id%4],sin(PI*u));
  }
 }
 V moonPoint(V p,double x,double z,boolean upright){
  return p.add(upright?v(x,z,.13*x):v(x,.013+.012*sin(25*z-t*4.3+x*6),z));
 }
 void crescent(V p,double r,double alpha,boolean upright){
  if(alpha<.01)return;
  V a=null,b=null;
  for(int j=0;j<=16;j++){
   double theta=PI*j/16,u=sin(theta),z=r*cos(theta);
   V c=moonPoint(p,-r*u,z,upright),e=moonPoint(p,-r*u*.43,z,upright);
   if(a!=null){
    g.quad(a,b,e,c,color(0xe4f4ff,alpha));
    if(!upright)light.quad(a,b,e,c,color(0xbde2ff,.37*alpha));
    stroke(a,c,r*.032,color(0xcfe8ff,alpha));
    if(upright){
     V dz=v(0,0,r*.18);
     g.quad(a,c,c.add(dz),a.add(dz),color(0x739ddd,alpha));
     g.quad(b,e,e.add(dz),b.add(dz),color(0xadcfff,alpha));
     g.quad(a.add(dz),b.add(dz),e.add(dz),c.add(dz),color(0xfafaff,alpha));
    }
   }
   a=c;b=e;
  }
 }
 void moon(Knot k,V p,double age,double order){
  double a=finale?age+(1.54-age)*smooth(0,.71,phase)+3*smooth(2.8,4.76,phase):age;
  double crest=finale?span(phase-1.42*order,.78,1.31,1.64,2.4):0;
  double glow=syn?span(bg,.2,2,4,6):0;
  double life=span(a,0,.26,k.air()?1.22:3.64,k.life());
  int silver=syn?mix(0xd1e4ff,SPECTRUM[k.id()%4],.48+.38*glow):0xd8eaff;
  if(tiny){g.disc(p,.26,t,8,color(silver,.6*life));return;}
  double r=k.radius()*(k.land()?1.18:1)*(.13+.87*smooth(.17,1,a));
  if(!k.air()&&!k.wet()){
   g.pond(p,r,t,low?1:3,n(10,18,24),color(mix(0x5997dd,0x21376a,night),life*(.63+.24*night)));
   crescent(p.add(v(r*.18,.052,0)),r*.73,span(a,.54,1,2.81,3.8)*(.74+.26*night),false);
  }else if(k.wet())g.sphere(p,r*.72,4,10,color(0x8db6ed,.23*life));
  V side=k.air()?k.side():v(1,0,0),along=k.air()?k.dir().cross(side):v(0,0,1);
  int waves=n(1,2,4);
  for(int j=0;j<waves;j++){
   double u=(a*.61+j/(double)waves)%1;
   double radius=r*(.17+.91*u+.36*crest);
   V prev=null;
   for(int z=0;z<=n(10,16,24);z++){
    double angle=z*Math.TAU/n(10,16,24);
    V at=p.add(side.mul(cos(angle)*radius)).add(along.mul(sin(angle)*radius)).add(v(0,.019+.009*sin(t*4+angle*3+j),0));
    if(prev!=null&&k.air())stroke(prev,at,.024,color(0x4464a1,sin(PI*u)*life*.83));
    if(prev!=null)stroke(prev,at,(k.air()?.015:.007)+.009*crest,color(silver,sin(PI*u)*life*(.61+.28*wave(angle*3+t))));
    prev=at;
   }
  }
  for(int j=0;j<n(0,4,8);j++){
   double u=(a*.89+noise(k.id(),j))%1;
   V at=p.add(polar(j*2.4+order,r*u,(.07+.32*crest+.19*noise(j,1))*sin(u*PI)));
   star(at,.034,silver,sin(u*PI)*life);
  }
  if(a<.3)g.sphere(p.add(v(0,.29*(1-a/.3),0)),.047,4,6,color(silver,life));
  h.halo(p,.7,color(silver,life*(.13+.47*crest+.21*glow)));
 }
 static V curve(V p,V a,V b,V c,double u){
  double h=u*u;
  return a.lerp(b,h*(3-2*u)).add(b.sub(p).mul(.5*u*(1-u)*(1-u))).sub(c.sub(a).mul(.5*h*(1-u)));
 }
 void weave(V planet){
  boolean ink=d.shape()==Trails.Shape.INK;
  double gather=ink?0:smooth(1,3.5,phase);
  int streaks=ink?n(1,1,2):n(1,2,3);
  V anchor=v(0,1.02,0);
  V previous=null;int group=-1;
  for(int i=1;i<count;i++){
   Knot a=knot(i-1),b=knot(i);
   if(a.strip()!=b.strip()){previous=null;continue;}
   Knot prev=knot(i-2),next=knot(i+1);
   V p=local(a),r=local(b);
   boolean nearby=link!=null&&b.at().sub(link.pt()).len()<4;
   if(nearby&&ink&&i%9==0){
    V tip=r.add(v(0,.025,0)),one=tip.add(b.side().mul(.15)),two=tip.add(b.dir().mul(.19));
    stroke(tip,one,.008,color(0xffe0a4,.92));stroke(one,two,.008,color(0xc7b4ff,.92));stroke(two,tip,.008,color(0xf4edfc,.92));
   }
   int steps=tiny?1:clamp((int)ceil(r.sub(p).len()*n(4,8,16)),1,22);
   double from=opacity(a)*smooth(0,1.56,a.dist()-knot(0).dist());
   double to=opacity(b)*smooth(0,1.56,b.dist()-knot(0).dist());
   V left=p,side=a.side();double w=width(a,ink),alpha=from;
   for(int j=1;j<=steps;j++){
    double u=j/(double)steps;
    V right=curve(prev.strip()==a.strip()?local(prev):p,p,r,next.strip()==b.strip()?local(next):r,u);
    V across=a.side().lerp(b.side(),u).norm();
    double width=width(a,ink)*(1-u)+width(b,ink)*u;
    double end=from*(1-u)+to*u;
    for(int s=0;s<(tiny?1:streaks);s++){
     double twist=ink?(b.air()?.49*sin(.89*b.dist())+s*1.17:s*.62):s*1.14+.26*sin(a.dist()+u*(b.dist()-a.dist())+t*.9);
     V x=side.mul(cos(twist)).add(a.dir().cross(side).mul(sin(twist))).mul(w);
     V y=across.mul(cos(twist)).add(b.dir().cross(across).mul(sin(twist))).mul(width);
     int rgb=ink?(s==0?0x070512:0x474251):mix(0x342177,d.palette().get(s),.52+.43*wave(b.dist()*.98+s));
     if(nearby&&!ink)rgb=mix(rgb,0xe8a6df,.43+.37*sin(link.time(System.nanoTime())*3));
     double power=ink?(s==0?.93:.36):.59;
     if(tiny)g.quad(left.sub(x),right.sub(y),right.add(y),left.add(x),color(rgb,alpha*power));
     else for(int sign=-1;sign<=1;sign+=2){
      double edge=ink?.65:0;
      ribbon(left,right,right.add(y.mul(sign)),left.add(x.mul(sign)),color(rgb,power*alpha),color(rgb,power*end),color(rgb,power*end*edge),color(rgb,power*alpha*edge));
     }
    }
    left=right;side=across;w=width;alpha=end;
   }
   if(tiny)continue;
   if(ink){
    int fibers=n(2,6,12);
    for(int j=0;j<fibers;j++){
     double k=(j%2==0?1:-1)*(.84+.74*noise(j,7));
     if(noise(j,b.id()/3)<.24)continue;
     int edge=syn&&r.len()<1.48?SPECTRUM[j%4]:mix(0x27232c,0xaaa3b6,night*.67);
     stroke(p.add(a.side().mul(k*width(a,true))),r.add(b.side().mul(k*w)),.002+.003*noise(j,0),color(edge,.72*alpha));
    }
    double front=span(phase-order(i)*1.14,.6,1,2.1,3.4);
    for(int j=0;j<n(0,1,3);j++){
     double k=.54*sin(a.dist()*1.7+j*2.1+t*.38);
     V up=v(0,.009,0);stroke(p.add(up).add(a.side().mul(k*w)),r.add(up).add(b.side().mul(k*w)),.004+.005*front,color(GOLD,alpha*(.49+.51*front)));
    }
    if(b.id()%n(23,8,4)==0||b.land()){
     for(int j=0;j<(b.land()?6:1);j++){
      V pt=r.add(b.side().mul((noise(b.id(),j)-.5)*.81));
      g.spark(pt,.014+.03*noise(b.id(),2),color(0x191521,alpha));
     }
    }
   }else{
    double flare=syn?span(bg-order(i),2.1,3.3,4,5):0;
    int stride=n(17,9,5);
    if(b.id()%stride==0){
     double rad=.053+.057*noise(b.id(),2);
     V star=r.add(b.side().mul(noise(b.id(),5)*.62-.31)).add(v(0,noise(b.id(),0)*.35,0));
     V target=anchor.add(polar(b.id()+t*2,.64*noise(b.id(),1),.09*sin(t+b.id())));
     V pos=star.lerp(target,gather).add(polar(b.id()+phase*3,sin(gather*PI)*.57,0));
     star(pos,rad,0xfffaff,(.62+.36*wave(t*3+b.id()))*alpha*(1+.62*flare));
     if(previous!=null&&group==b.strip()&&previous.sub(pos).len()<1.39&&b.id()/stride%5!=0&&!low)
      stroke(previous,pos,.005,color(0xbde4ff,alpha*.57));
     if(syn&&planet!=null&&pos.sub(planet).len()<1.68)stroke(pos,planet,.009,color(0xffedcb,.86*alpha));
     previous=pos;group=b.strip();
    }
    if(b.id()%n(100,50,25)==0)galaxy(r,.295,alpha*(1-gather),b.id());
    if(b.id()%n(9,3,2)==0)for(int j=0;j<(low?1:2);j++){
     V dust=r.add(b.side().mul(noise(b.id(),j)*.95-.475)).add(v(0,.14+.14*sin(t+j+b.id()),0));
     light.spark(dust.lerp(anchor,gather),.021,color(d.palette().get(b.id()%4),alpha*.85));
    }
    if(b.id()%3==0)h.halo(r,w*2,color(0x9d8aff,alpha*.45));
   }
  }
  if(finale&&ink&&phase>2.42)seal();
  if(finale&&!ink)galaxy(anchor,1.25*gather+smooth(5,7,phase),span(phase,1.41,3.33,5,7),-1);
 }
 double opacity(Knot k){
  double a=age(k);
  boolean ink=d.shape()==Trails.Shape.INK;
  double live=span(a,0,ink?.13:.39,ink?1.5:3,k.life());
  if(finale)live+=(1-live)*smooth(0,1,phase);
  if(finale)live*=1-smooth(ink?3.48:1,ink?5:3.59,phase);
  return live*(k.wet()?.52:1);
 }
 double width(Knot k,boolean ink){
  if(!ink)return (.21+.24*wave(k.dist()*.87+t*.75))*(1+.36*smooth(3,4,age(k)));
  double taper=finale?1-smooth(0,1,phase)*(1-smooth(0,.94,path.distance-k.dist())):1;
  return clamp(.026+.186*k.pressure()+.023*sin(5*k.dist()),.02,.175)*taper*(1+.63*smooth(1.5,3.2,age(k)));
 }
 void galaxy(V p,double radius,double alpha,int id){
  if(alpha<.02||radius<.01)return;
  boolean major=id<0;
  int arms=major?4:2,steps=major?n(16,28,48):n(5,10,15);
  for(int j=0;j<arms;j++){
   V prev=p;
   for(int i=1;i<=steps;i++){
    double u=(double)i/steps;
    V at=p.add(polar(Math.TAU*j/arms+t*(major?1.74:1.04)-5.8*sqrt(u),radius*u,.018*sin(i+t)).rotX(.29).rotY(id));
    int rgb=mix(0xfff2dc,d.palette().get(j%3),sqrt(u));
    stroke(prev,at,radius*.055*(1-u*.77),color(rgb,alpha*.81));
    if(!low||major)star(at.add(polar(i+id,.084*radius*noise(j,i),0)),radius*.037,rgb,alpha);
    if(major){
     V gap=polar(j*Math.TAU/arms+t*1.74-5.8*sqrt(u)+PI/2,radius*(.038+.11*u),0).rotX(.29).rotY(id);
     ribbon(prev.sub(gap),at.sub(gap),at.add(gap),prev.add(gap),color(rgb,.05*alpha),color(rgb,.08*alpha),color(rgb,.43*alpha),color(rgb,.39*alpha));
     if(i%4==0)h.halo(at,.33*radius,color(rgb,.49*alpha));
    }
    prev=at;
   }
  }
  star(p,radius*.19,0xfff4e3,alpha);h.halo(p,radius*1.73,color(0xc7acff,.61*alpha));
 }
 void seal(){
  double u=span(phase,2.43,2.87,3.58,4.86);
  if(u==0)return;
  Knot last=knot(count-1);
  V center=local(last).sub(last.dir().mul(.95)).add(v(0,.74+.19*(1-u),0));
  V x=v(.39*u,0,0),y=v(0,.39*u,0);
  int ink=color(0xef3d33,u);
  for(int sign=-1;sign<=1;sign+=2){
   V a=center.add(x.mul(sign)),b=center.add(y.mul(sign));
   stroke(a.sub(y),a.add(y),.025,ink);stroke(b.sub(x),b.add(x),.025,ink);
  }
  V prev=null;
  for(int i=0;i<=18;i++){
   double z=.71+4.99*i/18;
   V pt=center.add(x.mul(.64*cos(z))).add(y.mul(.69*sin(z)));
   if(prev!=null)stroke(prev,pt,.035,ink);prev=pt;
  }
  star(center.add(x.mul(.36)),.118*u,0xff7357,u);
 }
}

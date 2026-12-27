package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.Preferences;
import net.minecraft.world.entity.player.PlayerSkin;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.BodyMesh.*;
import dev.expertbridge.appearance.client.Geometry.V;
import dev.expertbridge.appearance.client.Geometry.Mesh;

/** Second art pass: distinct continuous 3D silhouettes, physical material changes and settled poses.
 * All paths are functions of age, not discrete phase state. Seek and late observers sample the same pose. */
final class ArrivalTimeline {
 static final double TAU=Math.PI*2;
 static Timeline.Frame sample(String id,double t,long seed,Timeline.Detail q,boolean reduce,float room,PlayerSkin skin,int parts){
  return switch(id){
   case "join.silk_weaving"->silk(t,seed,q,room,skin,parts);
   case "join.void_awakening"->abyss(t,seed,q,room,skin,parts);
   case "join.falling_star"->star(t,seed,q,room,skin,parts);
   case "join.blossom"->blossom(t,seed,q,room,skin,parts);
   default->time(t,seed,q,room,skin,parts);
  };
 }
 static double materialization(String id,double t){return switch(id){
  case "join.silk_weaving"->smooth(3.84,5.25,t);
  case "join.void_awakening"->smooth(5.10,6.45,t);
  case "join.falling_star"->smooth(2.83,5.05,t);
  // Build the face and shoulders inside the still-closed corolla.
  // Hold the lower front above the calyx until the outer petals separate.
  case "join.blossom"->.53*smooth(3.17,4.04,t)+.47*smooth(4.25,5.51,t);
  default->smooth(2.34,5.48,t);};}
 static Pose pose(String id,double t,double room){return pose(id,t,room,0);}
 static Pose pose(String id,double t,double room,int hands){
  var sample=Choreography.sample(id,t).clearance(Math.clamp((room-1.95)/1.6,0,1));
  if(id.equals("join.blossom")){
   var tracks=new HashMap<>(sample.tracks());
   double lift=.088*smooth(2.8,3.75,t)*end(4.55,5.90,t);
   tracks.compute("root_position",(key,position)->position.add(v(0,lift,0)));
   sample=new Choreography.Sample(tracks);
  }
  double duration=switch(id){
   case "join.silk_weaving","join.falling_star"->7;
   case "join.void_awakening"->8;
   default->9;
  };
  return new Pose(sample.heldArms(hands,smooth(duration-1.4,duration-.12,t)));
 }
 static V polar(double a,double r,double y){return v(Math.cos(a)*r,y,Math.sin(a)*r);}
 static double scale(double room){return Math.clamp((room-.4)/2.8,.26,1);}
 static int phase(double t,double a,double b,double c,double d){return t<a?0:t<b?1:t<c?2:t<d?3:4;}
 static List<Surface> base(List<Surface> all){return all.stream().filter(f->f.mask()==0).toList();}
 static void nativeBody(Timeline.Layer l,List<Surface> all,double amount){for(var f:all)skin(l.b,f,amount,0xffffff,ZERO,0);}
 static V bezier(V a,V b,V c,V d,double t){double u=1-t;return a.mul(u*u*u).add(b.mul(3*u*u*t)).add(c.mul(3*u*t*t)).add(d.mul(t*t*t));}
 static double end(double a,double b,double t){return 1-smooth(a,b,t);}
 static void ribbon(Mesh m,List<V> p,double width,double thickness,double twist,int col){ArrivalArt.ribbon(m,p,width,thickness,twist,col);}
 static void tube(Mesh m,List<V> p,double r,int sides,int col){if(p.size()<2||r<.0005)return;double[] widths=new double[p.size()];for(int i=0;i<widths.length;i++)widths[i]=r*(.15+.85*Math.sin(Math.PI*i/(widths.length-1)));m.tube(p,widths,sides,col);}
 static void jewel(Timeline.Layer l,V at,double size,double rot,int rgb,double opacity){
  if(size<.002||opacity<.005)return;
  l.g.authored("crystal_shard_0",at,v(size*.7,size*1.35,size*.7),v(.35,rot,.45),color(rgb,opacity));
 }
 static int silkRegion(int bone){return bone==1?0:bone==0?1:bone<=7?2:3;}
 static double wrapAxis(double a){return Math.copySign(Math.pow(Math.abs(a),.34),a);}
 static Timeline.Frame silk(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  var l=new Timeline.Layer(q);l.pose=pose("join.silk_weaving",t,room,q.hands());var all=surfaces(skin,parts,l.pose);
  double r=scale(room),gather=smooth(.03,1.12,t),weave=smooth(1.0,3.8,t),reveal=materialization("join.silk_weaving",t),release=smooth(4.75,6.15,t),fade=end(6.15,7,t);
  // Three deliberately unequal strokes gather from suspended anchors. Unlike a static helix,
  // the head of each moving thread actually travels and tightens around the forming loom.
  int feeds=q.count(3,4,5);
  for(int j=0;j<feeds;j++){
   double a=rand(seed,j,1)*TAU,delay=j*.17,reach=smooth(.10+delay,1.12+delay,t);
   double attach=smooth(.76+delay,2.50+delay,t),tail=end(2.35+delay,3.85+delay,t);
   double sweep=(.50+.70*rand(seed,j,4))*r;
   V source=polar(a,sweep,.18+rand(seed,j,2)*1.34);
   V target=l.pose.transform(1,v(.18*Math.cos(a),.25+.22*rand(seed,j,5),.165*Math.sin(a)));
   V guide=source.add(polar(a+1.12,.64*r,.33)),bend=target.add(polar(a-1.6,.69*r,.50));
   var path=new ArrayList<V>();
   for(int k=0;k<=43;k++){
    double f=k/43d,u=f*reach;
    V p=bezier(source,guide,bend,target,u);
    p=p.add(polar(a+f*3.1,.18*Math.sin(f*Math.PI)*Math.sin(t*1.76-f*6+j)*(1-attach)*r,.10*Math.sin(f*TAU+t*1.5)*(1-attach)*Math.sin(Math.PI*f)));
    // Progressive trailing root follows the head, not an opacity change of a finished ring.
    p=p.lerp(target,attach*.72*(1-f));path.add(p);
   }
   CinematicArt.thread(l,path,(j==0?.026:.012)*reach*tail,reach*tail,j==0||j==2);
   if(j==0&&path.size()>2)l.flare(path.getLast(),.046*reach,0xfff0d7,tail*reach*.66);
  }
  // Two principal, broad white silk arcs are the readable motif through all phases.
  // Their crossing point travels from torso to limbs; both ends remain joined to the loom.
  for(int j=0;j<2;j++){
   double show=smooth(.42+j*.23,1.44+j*.24,t),close=smooth(1.38+j*.25,3.54+j*.17,t),unwind=smooth(4.86+j*.14,6.35+j*.13,t),vis=show*end(6.70+j*.04,7,t);
   double cut=smooth(5.85+j*.12,6.98,t),exitAngle=rand(seed,j,31)*TAU;
   var p=new ArrayList<V>();int steps=q.count(30,40,52);double hand=j==0?1:-1;
   for(int k=0;k<=steps;k++){
    double f=cut+(1-cut)*k/(double)steps,u=f*show,theta=hand*(u*TAU*(.86+.33*close)+.36*t)+j*Math.PI;
    double radius=(.28+(.66-.40*close)*Math.sin(Math.PI*u)+unwind*(.18+.34*Math.sin(Math.PI*u)))*r;
    double height=.16+u*1.72+.21*Math.sin(u*TAU+theta*.4)*(1-close)+.29*unwind*Math.sin(u*Math.PI);
    V at=polar(theta,radius,height);double leave=smooth(5.58+j*.12+(1-f)*.32,6.93,t);
    p.add(at.add(polar(exitAngle+hand*.35*Math.sin(Math.PI*leave),leave*(1.16+.22*j)*r,leave*(.15+.22*f))));
   }
   CinematicArt.looseThread(l,p,(j==0?.021:.012)*vis*(1-.40*unwind)*Math.sqrt(1-cut),vis,j==0,q.previewDensity(),unwind);
  }
  // Body-by-body winding. Individual threads cross twice, with a tighter strand outside
  // a broader woven stroke. The shell reads before the player skin is materialized.
  boolean slim=skin.model()==net.minecraft.world.entity.player.PlayerModelType.SLIM;
  for(int bone=0;bone<14;bone++){
   int region=silkRegion(bone);double delay=region==0?0:region==1?.46:region==2?.96:1.55;
   double begin=1.03+delay+(bone>=2?(bone%3)*.10:0),complete=begin+1.18;
   double progress=smooth(begin,complete,t),peel=smooth(4.74+region*.18,6.05+region*.16,t);
   if(progress<.002)continue;
   double cx=0,rx=.153,rz=.153,lo=-.25,hi=0;
   if(bone==0){rx=rz=.282;lo=0;hi=.50;}
   else if(bone==1){rx=.285;rz=.155;lo=0;hi=.75;}
   else if(bone<=7){int section=(bone-2)%3;rx=slim?.117:.155;rz=.155;cx=section==0?(bone==2?-.056:.056):0;lo=section==2?-.125:-.25;hi=section==0?.125:0;}
   else{int section=(bone-8)%3;lo=section==0?-.375:section==1?-.25:-.125;}
   int strands=q.crowd()?(bone<=1?3:1):bone<=1?q.count(4,6,8):q.count(2,3,4);
   double breath=.016*Math.sin((t-3.5)*2.1)*CinematicArt.pulse(2.8,3.55,4.4,5.4,t);
   for(int j=0;j<strands;j++){
    double spin=j%2==0?1:-1,a=j*TAU/strands+bone*.39,lead=bone==0?.64:bone==1?.24:0;
    double localPeel=smooth(4.73+region*.14+j*.042-lead,6.27+region*.12+j*.026-lead,t);
    double visible=smooth(begin,begin+.35,t)*end(6.70+region*.035,7,t);
    double cut=smooth(5.65+region*.09+j*.048-lead,6.94+region*.009-lead,t);
    if(cut>=1)continue;
    visible*=1-(j==0?.08:.54)*localPeel;
    int group=bone<=1?bone:bone<=4?2:bone<=7?3:bone<=10?4:5;
    double exitAngle=rand(seed,group,41)*TAU+(rand(seed,bone*11+j,42)-.5)*.54;
    var path=new ArrayList<V>();int steps=q.count(22,30,38);
    for(int k=0;k<=steps;k++){
     double f=cut+(1-cut)*k/(double)steps,u=f*progress,angle=a+spin*u*TAU*(bone<=1?2.12:1.42)*(1-.90*localPeel)+localPeel*spin*.90;
     double over=.008*Math.sin(angle*strands+u*5)*(j%2==0?1:-1);
     V local=v(cx+(rx+breath+over)*wrapAxis(Math.cos(angle)),lo+(hi-lo)*u,(rz+breath+over)*wrapAxis(Math.sin(angle)));
     V fixed=l.pose.transform(bone,local);
     V outward=l.pose.transform(bone,v(Math.cos(angle),0,Math.sin(angle))).sub(l.pose.point(bone)).norm();
     double unfold=localPeel*(.11+.58*Math.pow(f,1.7))*r;
     V loose=fixed.add(outward.mul(unfold)).add(v(0,.15*localPeel*Math.sin(Math.PI*f)+.18*localPeel*f,0));
     // Pull the free tip away first; the remaining strand slides off the body along the same curve.
     double travel=smooth(5.28+region*.13+j*.041+(1-f)*.60-lead,6.84+region*.028+(1-f)*.075-lead,t);
     V sweep=polar(exitAngle+spin*.28*Math.sin(Math.PI*travel),(1.04+.72*f)*travel*r,(.07+.46*rand(seed,group,43))*travel+.32*travel*Math.sin(f*Math.PI)-.26*Math.sin(Math.PI*f)*Math.sin(Math.PI*travel));
     V fly=l.pose.point(bone).add(polar(exitAngle+spin*.25*Math.sin(f*Math.PI),(.24+.67*f)*r,.10+.34*Math.sin(Math.PI*f)));path.add(loose.lerp(fly,travel*.88).add(sweep));
    }
    double width=(bone<=1?.021:.014)*progress*(1-.51*localPeel)*Math.sqrt(visible)*Math.sqrt(1-cut);
    CinematicArt.looseThread(l,path,width,visible,j==0||j%3==0,q.previewDensity(),localPeel);
   }
  }
  // The actual skin is revealed inside the mesh rather than replacing it with a beige body.
  if(reveal>0)ArrivalArt.body(l,all,reveal,reveal,0xffe6c1);
  // A slow wave of heat/light travels through the taut weave, then only a few fibres follow the release.
  double charge=CinematicArt.pulse(3.42,4.06,4.72,5.38,t);
  for(int j=0;j<q.count(8,15,23);j++){
   double u=rand(seed,j,2),a=rand(seed,j,1)*TAU+1.7*weave+.8*release;
   double radius=(.28+.18*u+.66*release)*r;
   double follow=.10*Math.sin(t*1.8+j*.8)*fade;
   V at=polar(a,radius,.14+u*1.86+.25*release+follow);
   double vis=CinematicArt.pulse(1.7+u*.72,3.20+u*.35,5.55+u*.24,6.96,t);
   CinematicArt.mote(l,at,(.012+.011*u)*vis,0xffecd0,vis*.75);
   if(j%5==0)l.flare(at,.023*charge,0xfff3d9,charge*.45);
  }
  // A single, low, circular sweep settles with the fading fibres; no new burst at the end.
  double ring=CinematicArt.pulse(4.35,4.87,5.72,6.78,t);
  CinematicArt.ring(l,v(0,.065,0),(.39+.62*release)*r,.008*ring,.02,0,0xffd7a4,ring*.66,40);
  return l.result("white",phase(t,1.15,3.8,5.1,6.12));
 }

 static Timeline.Frame abyss(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  var l=new Timeline.Layer(q);l.pose=pose("join.void_awakening",t,room,q.hands());var all=surfaces(skin,parts,l.pose);
  double r=scale(room),open=smooth(.10,1.35,t),rise=smooth(1.12,3.55,t),reveal=materialization("join.void_awakening",t),bow=smooth(5.10,6.75,t),drain=smooth(6.30,7.80,t),fade=end(7.05,8,t);
  // Separate, fine gathering droplets join the same pressure pool, then the whole volume
  // swells as the character actually climbs through its surface.
  double pr=1.30*r*open*(1-.96*drain),ph=(.095+.15*rise+.035*Math.sin(t*2.15)*rise)*(1-drain)*open;
  ArrivalArt.pool(l.g,ZERO,pr,ph,t*.74,q.count(24,36,48),color(0x343043,fade));
  for(int j=0;j<3;j++){
   double a=CinematicArt.pulse(.25+j*.28,1.24+j*.42,4.75+j*.35,7.42,t)*(1-drain);
   double radius=(.34+.31*j)*pr;CinematicArt.ring(l,v(0,.052+ph*(.42+.03*j),0),radius,.008*a,0,t*.07+j,0x9a8eb2,a*.72,36);
  }
  for(int j=0;j<q.count(6,10,15);j++){
   double a=j*TAU/15+rand(seed,j,1),u=rand(seed,j,2),travel=smooth(.06+u*.28,.73+u*.73,t),vis=smooth(.05+u*.25,.26+u*.33,t)*end(.77+u*.5,1.38+u*.44,t);
   V at=polar(a,(.32+u*.96)*r*(1-.82*travel),.07+.45*Math.sin(Math.PI*travel)*u);
   l.g.authored("tear",at,v(.051,.095,.051).mul(vis),v(0,a,.13),color(0x292639,vis));
  }
  // Thin wet ridges travel across the black pool, catching a cool light as the pressure rises.
  for(int j=0;j<3;j++){
   double vis=CinematicArt.pulse(.26+j*.11,.9+j*.15,4.90+j*.21,7.50,t)*(1-drain);
   var wet=new ArrayList<V>();for(int k=0;k<=40;k++){double u=k/40d,a=j*2.1+t*.42+u*TAU*.83;double rr=pr*(.22+.60*u);
    wet.add(polar(a,rr,.033+ph*(.39+.22*Math.sin(u*Math.PI))+.018*Math.sin(u*12-t*3))); }
   ribbon(l.g,wet,.010*vis,.003*vis,.1,color(0x9b90b5,vis*.55));
  }
  double frontSign=-1;
  for(var f:all)if(f.bone()==0&&f.mask()==0){float uc=0,vc=0;for(int k=0;k<8;k+=2){uc+=f.uv()[k]/4;vc+=f.uv()[k+1]/4;}
   if(uc>.126&&uc<.249&&vc>.126&&vc<.249){frontSign=Math.signum(f.center().z()-l.pose.transform(0,v(0,.25,0)).z());break;}}
  int n=q.count(6,8,10);
  // The same appendages grow out of the fluid like curved roots. Rear towers and small
  // foreground tendrils are layered, and their curled tips lag the stem while bowing.
  for(int j=0;j<n;j++){
   double a=j*TAU/n+rand(seed,j,1)*.23,rear=Math.pow((1-frontSign*Math.sin(a))*.5,1.65),delay=.11*j+rand(seed,j,2)*.24;
   double grow=smooth(.65+delay,3.62+delay*.35,t),fan=smooth(2.05+delay*.25,4.24+delay*.28,t);
   double stoop=smooth(4.88+delay*.67,6.14+delay*.60,t),withdraw=smooth(6.15+delay*.28,7.62+delay*.20,t);
   double h=Math.min(Math.max(.26,room-.17),(.16+fan*(.48+rear*(1.60+.68*rand(seed,j,3))+.19*rand(seed,j,5)))*(1-.91*stoop)*(1-withdraw));
   double rr=(.56+.40*fan)*r*(1-.92*withdraw),left=j%2==0?1:-1,curving=.56*Math.sin(Math.PI*stoop)*r;
   V root=polar(a,rr,.035+ph*.33);
   V shoulder=polar(a-left*.18,rr*.83+curving,.04+h*.38);
   V crown=polar(a+left*(.19+.44*rand(seed,j,7)),(.60+.56*fan)*r*(1-withdraw)+curving,h*1.10);
   V tip=polar(a+left*(.39+.69*rand(seed,j,8)),(.48+.64*fan)*r*(1-withdraw)+curving,h);
   var path=new ArrayList<V>();int steps=q.count(22,32,40);
   for(int k=0;k<=steps;k++){
    double x=k/(double)steps,u=x*grow,follow=Math.sin(Math.PI*u)*(.045+.10*fan)*(1-withdraw);
    V p=bezier(root,shoulder,crown,tip,u);
    p=p.add(polar(a+left*Math.PI/2,follow*Math.sin(t*1.9+j*.9-u*6),.028*Math.sin(t*2.1+j-u*4)*fan));
    p=p.add(polar(a+left*.8,.16*fan*Math.pow(u,4)*Math.sin(t*1.35-j*.42)*(1-withdraw),-.09*fan*Math.pow(u,5)));
    path.add(p);
   }
   double rad=(.105+.078*rear+.044*rand(seed,j,4))*grow*(1-.94*withdraw);
   int hue=j%3==0?0x555168:j%3==1?0x39374c:0x45415b;
   ArrivalArt.tendril(l.g,l.light,path,rad,j*.34,q.count(7,9,10),color(hue,fade),grow*fade*(1-withdraw)*.43);
   // Uneven, delicate daughter tendrils grow from the main stem, not independent loops.
   if(j%2==0&&q.quality()!=Preferences.Quality.LOW){
    double branch=smooth(2.55+delay*.32,4.38+delay*.28,t)*(1-withdraw);
    var branchPath=new ArrayList<V>();V start=CinematicArt.along(path,.48);
    V out=start.add(polar(a+left*1.12,.42*r*branch,.31*branch));
    V b=start.add(polar(a+left*.85,.18*r*branch,.24*branch));
    for(int k=0;k<=14;k++){double u=k/14d*branch;branchPath.add(bezier(start,b,out.add(v(0,.14*branch,0)),out,u));}
    ArrivalArt.tendril(l.g,l.light,branchPath,rad*.30*branch,j*.5,6,color(hue,fade*.9),0);
   }
  }
  // Reveal starts below the pool; the head emerges first. Nothing below the liquid surface is rendered.
  CinematicArt.emerges(l,all,.035*end(6.6,7.55,t)-.016,reveal,0x29283b,false);
  // The moving reflection follows gravity on each posed surface. The crowd
  // tier retains the original specular material without the close-up detail.
  if(t>2.44&&reveal<1&&!q.crowd()){
   for(var f:base(all))CinematicArt.wetRim(l.light,f,t,reveal,.035*end(6.6,7.55,t)-.016);
  }
  double eyes=smooth(1.78,2.20,t)*end(5.25,5.76,t);
  for(var f:all)if(f.bone()==0&&f.mask()==0){float uc=0,vc=0;for(int k=0;k<8;k+=2){uc+=f.uv()[k]/4;vc+=f.uv()[k+1]/4;}
   if(uc<=.126||uc>=.249||vc<=.126||vc>=.249)continue;V outward=f.center().sub(l.pose.transform(0,v(0,.25,0))).norm();
   for(double u:new double[]{10.35/64,13.65/64}){
    double y=12.85/64;V at=uvPoint(f,u,y).add(outward.mul(.036));double vis=eyes*smooth(.06,.32,at.y());
    if(vis>.005){
     // Build the eye as a face-aligned solid facet. The base white material is visible
     // even in the preview path that may sort emissive geometry differently from world.
     double w=.0108*vis,h=.0046*vis;
     V a=uvPoint(f,u-w,y-h).add(outward.mul(.030)),b=uvPoint(f,u+w,y-h).add(outward.mul(.030));
     V c=uvPoint(f,u+w,y+h).add(outward.mul(.030)),d=uvPoint(f,u-w,y+h).add(outward.mul(.030));
     int col=color(0xf3f4ff,vis);l.g.quad(a,b,c,d,col);l.g.quad(d,c,b,a,col);
     V raise=outward.mul(.004);l.light.quad(a.add(raise),b.add(raise),c.add(raise),d.add(raise),color(0xffffff,vis*.85));
     l.flare(at,.035*vis,0xfffcff,vis*.48);
    }
   }break;}
  // The ink visibly runs DOWN the original head/torso/limbs. Each streak grows a falling
  // tip and then separates into a heavy droplet, leaving the skin above it dry.
  if(t>5.04){
   var sideFaces=base(all).stream().filter(f->Math.abs(normal(f).y())<.64&&f.center().y()>.22).toList();
   for(int j=0;j<q.count(13,23,34)&&!sideFaces.isEmpty();j++){
    Surface f=sideFaces.get(Math.min(sideFaces.size()-1,(int)(rand(seed,j,12)*sideFaces.size())));
    double u=.13+.74*rand(seed,j,13),w=.17+.66*rand(seed,j,14);
    V at=f.vertices()[0].lerp(f.vertices()[1],u).lerp(f.vertices()[3].lerp(f.vertices()[2],u),w);
    if(at.y()<.24)continue;V outward=normal(f);V horizontal=v(outward.x(),0,outward.z()).norm();
    double start=5.04+Math.clamp((2.26-at.y())/2.26,0,1)*.92+.19*rand(seed,j,15);
    double duration=.60+.46*Math.clamp(at.y()/2,0,1)+.10*rand(seed,j,16);
    double travel=Math.clamp((t-start)/duration,0,1),vis=smooth(start,start+.15,t)*end(start+duration-.12,start+duration,t);
    if(vis>.003&&travel<1){
     var path=new ArrayList<V>();double tail=travel*(.56+.36*smooth(.44,1,travel));
     for(int k=0;k<=13;k++){double ftime=tail+(travel-tail)*k/13d;path.add(CinematicArt.inkFall(at,horizontal,ftime));}
     double width=(.031+.020*rand(seed,j,17))*vis;
     ArrivalArt.tendril(l.g,l.light,path,width,j*.31,6,color(j%3==0?0x363448:0x1b1a29,vis),0);
     V drop=path.getLast();
     V glint=drop.add(horizontal.mul(width*.68));
     l.light.line(glint,glint.add(v(0,width*1.12,0)),width*.21,color(0xb4bdff,.69*vis));
     l.g.authored("tear",drop,v(width*.68,width*2.35,width*.68),v(0,j*.9,0),color(0x282639,vis));
    }
    double splash=CinematicArt.pulse(start+duration-.025,start+duration+.06,start+duration+.19,start+duration+.44,t);
    if(splash>.008){V contact=CinematicArt.inkFall(at,horizontal,1);double expand=smooth(start+duration,start+duration+.44,t);CinematicArt.ring(l,contact,.025+.15*expand,.006*splash,0,0,0x635a7b,splash*.76,20);}
   }
  }
  // Large coherent liquid ribbons remain visibly on the newly exposed skin instead of
  // merely changing the dark polygon's opacity. Their tips accelerate toward the pool.
  if(t>5.04){
   int trails=q.count(6,9,13);
   for(int j=0;j<trails;j++){
    int side=j%4;double a=(frontSign>0?Math.PI/2:-Math.PI/2)+side*Math.PI/2;
    double shift=(rand(seed,j,60)-.5)*.49,startY=(j%3==0?1.99:1.55+.24*rand(seed,j,61));
    double start=5.04+(2.06-startY)*.45+.32*rand(seed,j,62),duration=1.38+.32*rand(seed,j,63);
    double travel=Math.clamp((t-start)/duration,0,1),vis=CinematicArt.pulse(start,start+.13,start+duration-.16,start+duration,t);
    V outward=polar(a,1,0),sideways=polar(a+Math.PI/2,1,0);
    if(vis>.003&&travel<1){
     var path=new ArrayList<V>();var shine=new ArrayList<V>();double tail=Math.max(0,travel-.29-.12*rand(seed,j,64));double[] widths=new double[15];
     for(int k=0;k<=14;k++){
      double f=k/14d,u=tail+(travel-tail)*f;
      double y=.065+(startY-.065)*(1-u*u),distance=.307+.088*u-.061*Math.sin(Math.PI*u);
      double curl=(.035+.026*Math.sin(j))*(1-u)*Math.sin(8*u+j*.73);
      V at=outward.mul(distance).add(sideways.mul(shift+curl)).add(v(0,y,0));
      path.add(at);shine.add(at.add(outward.mul(.022)));widths[k]=(.012+.036*f*f)*vis*(.78+.22*Math.sin(7*u+j));
     }
     l.g.tube(path,widths,7,color(0x252336,vis));
     ribbon(l.g,shine,.0075*vis,.003*vis,.1,color(0x76708a,vis*.82));
     V tip=path.getLast();l.g.authored("tear",tip,v(.047,.112,.047).mul(vis),v(0,a,.05),color(0x211e2c,vis));
    }
    double splash=CinematicArt.pulse(start+duration-.02,start+duration+.10,start+duration+.26,start+duration+.54,t);
    if(splash>.008){V contact=outward.mul(.39).add(sideways.mul(shift)).add(v(0,.065,0));CinematicArt.ring(l,contact,.025+.18*smooth(start+duration,start+duration+.54,t),.008*splash,0,0,0x766b87,splash*.72,24);}
   }
  }
  // Existing free beads also obey gravity in the exit phase. No black fragments fly up.
  for(int j=0;j<q.count(9,17,25);j++){
   double u=rand(seed,j,2),a=rand(seed,j,1)*TAU+.36*Math.min(t,5.1);
   double fall=smooth(5.05+u*.36,6.68+u*.27,t),vis=CinematicArt.pulse(1.55+.45*u,2.65+.55*u,6.5+u*.25,7.23,t)*(1-drain);
   double up=.10+(.20+.49*u)*rise+.09*Math.sin(Math.min(t,5.1)*1.5+j);
   V at=polar(a,(.27+u*.92)*r*(1-.65*fall),.055+Math.max(0,up-.055)*(1-fall*fall));
   l.g.authored("tear",at,v(.032,.070+.030*fall,.032).mul(vis),v(0,a,.13*(1-fall)),color(0x393346,vis*.90));
  }
  return l.result("void",phase(t,1.25,3.45,5.25,6.7));
 }
 static V uvPoint(Surface f,double u,double v){
  float[] uv=f.uv();double a=uv[2]-uv[0],b=uv[6]-uv[0],c=uv[3]-uv[1],d=uv[7]-uv[1],det=a*d-b*c;
  if(Math.abs(det)<1e-10)return f.center();
  double x=(d*(u-uv[0])-b*(v-uv[1]))/det,y=(-c*(u-uv[0])+a*(v-uv[1]))/det;
  return f.vertices()[0].add(f.vertices()[1].sub(f.vertices()[0]).mul(x)).add(f.vertices()[3].sub(f.vertices()[0]).mul(y));
 }
 static Timeline.Frame star(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  return ArrivalCinematics.star(t,seed,q,room,skin,parts);
 }
 static Timeline.Frame blossom(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  return ArrivalCinematics.blossom(t,seed,q,room,skin,parts);
 }

 // A crosswind bends into the skin. travel=1 is upstream, 0 is the exact rig.
 static V reverseOffset(Volume piece,long seed,int j,double travel,double room){
  if(travel<=1e-9)return ZERO;
  double h=.39+1.12*rand(seed,j,2),z=(rand(seed,j,3)-.5)*1.25;
  return v(-(2.15+.42*rand(seed,j,1))*scale(room)-piece.center().x(),
           h-piece.center().y(),z-piece.center().z()).mul(travel);
 }
 static V rewindPath(Volume piece,long seed,int j,double travel,double room){
  if(travel<=1e-9)return ZERO;
  double phi=rand(seed,j,4)*TAU,arc=Math.sin(Math.PI*travel),wave=phi+travel*5.4;
  V offset=reverseOffset(piece,seed,j,travel,room).add(v(0,.27*Math.sin(wave),.44*Math.cos(wave)).mul(arc));
  double y=piece.center().y(),half=piece.half().y();
  double spare=Math.max(.001,offset.y()>0?Math.max(2.07,(room+.25)/.9375-.04)-y-half:y-half);
  double vertical=offset.y(),limit=spare*.8;
  if(Math.abs(vertical)>limit)
   vertical=Math.copySign(limit+.2*spare*Math.tanh((Math.abs(vertical)-limit)/(.2*spare)),vertical);
  return v(offset.x(),vertical,offset.z());
 }
 // Loose grains keep moving past the actor. Coherent gusts with fine depth and speed variation.
 static V wind(long seed,int j,double u,double r){
  double lane=j%5,phase=lane*1.41+u*5.6,eddy=Math.sin(u*Math.PI);
  return v((u-.5)*5.35*r,.36+.32*lane+.18*Math.sin(phase)+.19*(rand(seed,j,18)-.5),
    (.29+.34*eddy)*Math.cos(phase)+.33*(rand(seed,j,19)-.5));
 }
 static void crosswind(Timeline.Layer l,double t,long seed,Timeline.Detail q,double r){
  int count=q.count(98,196,358);
  for(int j=0;j<count;j++){
   double life=1.28+rand(seed,j,13)*.89;
   double u=(t-5.62*rand(seed,j,14))/life;
   if(u<=0||u>=1)continue;
   double vis=smooth(0,.18,u)*end(.78,1,u);
   V at=wind(seed,j,u,r);
   int tint=j%6==0?0xfff0cc:j%3==0?0xe19037:0xffc15e;
   double size=(.012+.017*rand(seed,j,15))*vis;
   l.g.spark(at,size,color(tint,vis));
   if(j%3==0)l.light.line(at,wind(seed,j,u-.041,r),.005*vis,color(tint,.69*vis));
  }
  for(int j=0;j<(q.crowd()?3:10);j++){
   double u=(t-j*.54)/1.96;
   if(u<=0||u>1.31)continue;
   double[] widths=new double[15];var trail=new ArrayList<V>();
   for(int k=0;k<15;k++){
    double a=Math.clamp(u-.31*k/14,0,1);
    widths[k]=.007*Math.sin(k*Math.PI/14)*smooth(0,.22,a)*end(.72,1,a);
    trail.add(wind(seed,j,a,r));
   }
   l.light.tube(trail,widths,4,color(0xffcd86,.44));
  }
 }
 // A single wind front crosses both skin and equipment in rig space.
 static double sandTime(V p){
  return Math.clamp(3.88+1.83*p.x()+.30*Math.sin(5.3*p.y()+1.8*p.z())+.15*Math.sin(9*p.z()-3*p.y())+.085*Math.sin(35*p.x()+17*p.z()+29*p.y()),2.64,5.19);
 }
 static double deposition(V p,double time){
  double at=sandTime(p);
  return smooth(at-.26,at+.25,time);
 }
 static void deposit(Mesh dst,Mesh glow,V[] p,float[] uv,int tint,double t){
  if(t<2.33)return;
  if(t>=5.47){dst.quad(p[0],p[1],p[2],p[3],uv,color(tint,1));return;}
  V across=p[1].sub(p[0]),down=p[3].sub(p[0]),normal=across.cross(down).norm();
  int nx=glow.compact?1:Math.clamp((int)Math.round(across.len()*9),1,7);
  int ny=glow.compact?1:Math.clamp((int)Math.round(down.len()*9),1,7);
  int[] colors=new int[4],gold=new int[4];float[] coords=new float[8];V[] cell=new V[4];
  for(int j=0;j<ny;j++)for(int i=0;i<nx;i++){
   boolean lit=false;
   for(int k=0;k<4;k++){
    double u=(i+((k==1||k==2)?1:0))/(double)nx,w=(j+(k>1?1:0))/(double)ny;
    cell[k]=p[0].add(across.mul(u)).add(down.mul(w));
    for(int q=0;q<2;q++)coords[2*k+q]=(float)(uv[q]+(uv[q+2]-uv[q])*u+(uv[q+6]-uv[q])*w);
    double value=deposition(cell[k],t),shine=4*value*(1-value);
    colors[k]=color(mix(tint,0xffcf78,shine*.92),value);
    gold[k]=color(0xffbb60,.42*shine);lit|=shine>.025;
   }
   dst.quadColors(cell[0],cell[1],cell[2],cell[3],coords,colors);
   if(lit&&!glow.compact){
    V n=normal.mul(.002);
    glow.quadColors(cell[0].add(n),cell[1].add(n),cell[2].add(n),cell[3].add(n),coords,gold);
    V at=cell[0].lerp(cell[2],.5);
    double a=deposition(at,t),strength=4*a*(1-a);
    if(strength>.18){
     V grain=at.add(normal.mul(.02)).add(v(-.14,.045*Math.sin(at.y()*45),.08*Math.sin(at.x()*32)).mul(1-a));
     glow.spark(grain,.016*strength,color(0xffcd6f,.87*strength));
    }
   }
  }
 }
 static V clockPoint(V center,V local,double tilt,double yaw){return local.rotX(tilt).rotY(yaw).add(center);}
 static void clockRim(Mesh m,V center,double radius,double thick,double depth,double tilt,double yaw,int rgb,double opacity){
  if(radius<.008||thick<.001||depth<.001)return;
  int n=m.compact?24:48;V[][] ring=new V[n][4];
  for(int j=0;j<n;j++){double a=j*TAU/n;for(int k=0;k<4;k++){double r=radius+(k==0||k==3?-thick:thick),z=(k<2?-depth:depth);ring[j][k]=clockPoint(center,v(Math.cos(a)*r,Math.sin(a)*r,z),tilt,yaw);}}
  for(int j=0;j<n;j++){int k=(j+1)%n;for(int u=0;u<4;u++){int v=(u+1)%4;ArrivalArt.face(m,ring[j][u],ring[k][u],ring[k][v],ring[j][v],color(shade(rgb,u==2?1:.80),opacity));}}
 }
 /** Each closed rim segment owns its local transformation during dissolution.
  * At zero fracture all 16 pieces tile the same circular brass structure. */
 static void clockSection(Mesh m,V center,double radius,double thick,double depth,double a,double span,double tilt,double yaw,double contraction,int rgb,double opacity){
  if(radius<.008||thick<.001||depth<.001||contraction<.002)return;
  int n=m.compact?1:4;V[][] ring=new V[n+1][4];V pivot=v(Math.cos(a+span*.5)*radius,Math.sin(a+span*.5)*radius,0);
  for(int j=0;j<=n;j++){double angle=a+j*span/n;for(int k=0;k<4;k++){
   double r=radius+(k==0||k==3?-thick:thick),z=(k<2?-depth:depth);
   V local=v(Math.cos(angle)*r,Math.sin(angle)*r,z);ring[j][k]=clockPoint(center,pivot.add(local.sub(pivot).mul(contraction)),tilt,yaw);
  }}
  for(int j=0;j<n;j++)for(int u=0;u<4;u++){int v=(u+1)%4;ArrivalArt.face(m,ring[j][u],ring[j+1][u],ring[j+1][v],ring[j][v],color(shade(rgb,u==2?1:.80),opacity));}
  ArrivalArt.face(m,ring[0][3],ring[0][2],ring[0][1],ring[0][0],color(rgb,opacity));
  ArrivalArt.face(m,ring[n][0],ring[n][1],ring[n][2],ring[n][3],color(rgb,opacity));
 }
 static V hand(V center,double radius,double angle,double z,double tilt,double yaw){return clockPoint(center,v(Math.sin(angle)*radius,Math.cos(angle)*radius,z),tilt,yaw);}
 static Timeline.Frame time(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  var l=new Timeline.Layer(q);l.pose=pose("join.sands_of_time",t,room,q.hands());var all=surfaces(skin,parts,l.pose);double r=scale(room);
  double build=smooth(.18,1.33,t),fade=end(8.35,9,t);
  crosswind(l,t,seed,q,r);
  if(t<5.80){
   var pieces=volumes(skin,q.quality());
   for(int j=0;j<pieces.size();j++){
    var piece=pieces.get(j);
    // The windward side catches first. Shoulders, face and boots fill in overlapping waves.
    double settle=sandTime(piece.center())+.24+.24*rand(seed,j,7);
    double start=Math.max(.04,settle-1.94-.76*rand(seed,j,10));
    if(t<start)continue;
    if(t<settle+.16){
     int grains=q.crowd()?2:q.count(4,6,8);
     for(int k=0;k<grains;k++){
      double lag=.22*rand(seed,11*j+k,26),u=end(start+lag,settle-.15+lag,t);
      double glow=smooth(start+lag,start+lag+.32,t)*end(settle-.27,settle+.14,t);
      if(glow<.002)continue;
      V drift=randomVec(seed,11*j+k+323).mul(.08+.19*u);
      V at=piece.center().add(rewindPath(piece,seed,j,u,room)).add(drift);
      int tint=k%4==0?0xffefba:k%3==0?0xc57427:0xffbf55;
      l.g.spark(at,(.012+.015*rand(seed,11*j+k,21))*glow,color(tint,glow));
      if(k==0&&u>.01){
       V from=piece.center().add(rewindPath(piece,seed,j,Math.min(1,u+.048),room)).add(drift);
       l.light.line(at,from,.006*glow,color(0xffdc97,.76*glow));
      }
     }
    }
   }
   for(var f:all)deposit(l.b,l.light,f.vertices(),f.uv(),0xffffff,t);
  }else nativeBody(l,all,1);
  double radius=Math.min(1.33,Math.max(.59,room*.45)),tilt=.12+.08*Math.sin(t*.43),yaw=.18+.17*Math.sin(t*.49);
  V center=v(-.68*(1-smooth(2,3.2,room)),Math.min(room*.54,1.30),-.69*Math.max(.78,r));
  // Each heavy engraved bezel section visibly slots into the frame before the rewind begins.
  // Those very same sections detach in waves and shrink into falling sand at the end.
  double retain=end(7.32,8.87,t);int sections=q.count(12,16,20);
  for(int j=0;j<sections;j++){
   double angle=j*TAU/sections,section=TAU/sections-.016,arrival=smooth(.16+j*.035,1.22+j*.018,t),breakup=smooth(7.34+(j%8)*.047,8.63+(j%5)*.032,t),collapse=end(8.08+(j%7)*.046,8.99,t);
   V offset=polar(angle+.4,(1-arrival)*.39*r+breakup*(.17+.28*rand(seed,j,5))*r,-breakup*breakup*(.28+rand(seed,j,3)*.95));V c=center.add(offset);
   double turn=tilt+(j%2==0?1:-1)*breakup*.51;double y=yaw+(1-arrival)*.15;
   clockSection(l.g,c,radius,.066*r,.082*r,angle,section,turn,y,collapse*arrival,0xcb9b53,arrival*fade);
   clockSection(l.g,c,radius*.80,.026*r,.059*r,angle,section,turn,y,collapse*arrival,0x987143,arrival*fade);
   clockSection(l.light,c,radius*.951,.008*r,.087*r,angle,section,turn,y,collapse*arrival,0xffdfa0,arrival*fade*.76);
  }
  // Small brass teeth around the outer rim and a second tier of engravings bring depth to the clock.
  for(int j=0;j<60;j+=q.crowd()?5:1){double a=j*TAU/60,localBuild=smooth(.24+j*.008,1.25+j*.006,t),localShatter=smooth(7.32+(j%12)*.031,8.64+(j%7)*.026,t),size=localBuild*end(8.25,9,t);
   V at=clockPoint(center,v(Math.cos(a)*radius*.87,Math.sin(a)*radius*.87,.085*r),tilt,yaw);
   V p=at.add(polar(a+.7,localShatter*(.21+.46*rand(seed,j,6))*r,-localShatter*localShatter*(.35+rand(seed,j,2)*.94)));
   double major=j%5==0?1:.40;V half=v(.025,.092*major,.036).mul(r*size);
   l.g.box(p,half,v(tilt,yaw,-a+Math.PI/2+localShatter*(j%3-1)*2.1),color(j%5==0?0xf5cc81:0xb18443,localBuild*fade));
   if(j%5==0){V outer=clockPoint(center,v(Math.cos(a)*radius,Math.sin(a)*radius,.035*r),tilt,yaw);l.g.line(p,p.lerp(outer,retain),.018*retain*r,color(0x90613a,build*retain*fade));}
  }
  // Two intermeshing visible spur gears, softly lit with counter-rotation.
  double gearVis=CinematicArt.pulse(.68,1.46,7.20,8.70,t);
  double reverse=TAU*1.32*smooth(1.42,5.80,t),tick=.30*smooth(6.84,7.03,t);
  V gearA=clockPoint(center,v(-radius*.53,-radius*.32,-.095*r),tilt,yaw);
  V gearB=gearA.add(v(.370,-.205,0).rotY(yaw).mul(r*gearVis));
  CinematicArt.gear(l,gearA,.23*r*gearVis,.036*r,gearVis,yaw,-reverse*1.5+tick,14,0xb38349);
  CinematicArt.gear(l,gearB,.181*r*gearVis,.030*r,gearVis,yaw,(reverse*1.5-tick)*14/11+Math.PI/11,11,0xd3a65c);
  // Long backward rotation, a clear stop, then one small forward click at the hero beat.
  double angle=.72+1.10*smooth(.28,1.33,t)-reverse+tick;
  for(int j=0;j<2;j++){double a=angle*(j==0?1:.245)+j*1.3,length=radius*(j==0?.72:.48)*build*retain;
   V hub=hand(center,0,a,.13*r,tilt,yaw),tip=hand(center,length,a,.13*r,tilt,yaw),tail=hand(center,-length*.19,a,.13*r,tilt,yaw);
   var p=List.of(tail,hub,hub.lerp(tip,.64),tip);
   ribbon(l.g,p,(j==0?.040:.058)*retain*r*build,.027*retain*r*build,.075,color(j==0?0xffe3ab:0xc79552,build*retain*fade));
   CinematicArt.mote(l,tip,.037*retain*build,0xffd48c,build*retain*fade);
  }
  l.g.authored("crystal_shard_1",clockPoint(center,v(0,0,.12),tilt,yaw),v(.095,.095,.075).mul(build*retain*r),v(0,yaw,angle),color(0xffd38c,build*retain*fade));
  // The actual brass rim crumbles at the end into fine grains rather than simply scaling out.
  for(int j=0;j<q.count(20,36,54);j++){
   double a=rand(seed,j,70)*TAU,birth=7.22+.60*rand(seed,j,71),age=Math.max(0,t-birth);
   double vis=CinematicArt.pulse(birth,birth+.12,birth+.42,8.98,t);
   if(vis>.004){V from=clockPoint(center,v(Math.cos(a)*radius,Math.sin(a)*radius,.064*r),tilt,yaw);
    V at=from.add(polar(a+.2,(.1+.36*rand(seed,j,72))*age*r, .13*age-2.45*age*age));at=v(at.x(),Math.max(.035,at.y()),at.z());
    CinematicArt.mote(l,at,(.010+.015*rand(seed,j,73))*vis, j%4==0?0xffdba0:0xc49152,vis);
   }
  }
  return l.result("white",phase(t,1.35,3.10,5.80,7.40));
 }
}

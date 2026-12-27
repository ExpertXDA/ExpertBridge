package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.Preferences;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import dev.expertbridge.appearance.client.Geometry.V;
import dev.expertbridge.appearance.client.Geometry.Mesh;
import static dev.expertbridge.appearance.client.BodyMesh.*;

/** A single continuous, seeded timeline. The same frame is rendered by both PIP and world. */
final class Timeline {
 static Identifier tex(String name){return Identifier.parse("bridge_appearance:textures/"+name+".png");}
 static final Identifier WHITE=tex("white"),GLINT=tex("glint");
 record Fragment(Volume piece,V offset,V rotation,double scale,double alpha){}
 record Frame(Mesh skin,Mesh geometry,Mesh pigment,Mesh light,Mesh halos,Mesh moon,Mesh detached,String texture,int phase,boolean accent,Pose bodyPose,Pose soulPose,List<Fragment> fragments,Scan scan){
   void submit(PoseStack poses,SubmitNodeCollector collector,Identifier skinTexture,boolean nativeBody,int bodyLight){
    // Minecraft groups custom submits by RenderType inside each order. A transparent
    // texel with nonzero texture alpha can still write depth before the base skin.
    if(!nativeBody)skin.submit(poses,collector.order(0),skinTexture,false,bodyLight);
    pigment.submit(poses,collector.order(1),tex(texture));geometry.submit(poses,collector.order(4),WHITE);
    // A very faint fragment still writes depth. Sort it separately, after
    // the continuous surface, so it cannot punch a hole through that surface.
    if(detached!=null)detached.submit(poses,collector.order(2),tex(texture));
    moon.submit(poses,collector.order(4),tex("moon"));light.submit(poses,collector.order(5),WHITE,true);halos.submit(poses,collector.order(6),GLINT,true);
   }
 }
 // This tier is internal. Profiles, protocol and animation clocks are unchanged.
 record Detail(Preferences.Quality quality,boolean crowd,int hands,double previewDensity){
  Detail(Preferences.Quality quality,boolean crowd,int hands){this(quality,crowd,hands,0);}
  Detail(Preferences.Quality quality,boolean crowd){this(quality,crowd,0);}
  int count(int low,int medium,int high){
   if(!crowd)return quality.count(low,medium,high);
   if(low<=4)return low;
   return Math.max(4,(low*2+4)/5);
  }
 }
 static final class Layer{
  Layer(Detail detail){
   g.compact=p.compact=light.compact=moon.compact=halo.compact=detail.crowd();
  }
  final Mesh b=new Mesh(),g=new Mesh(),p=new Mesh(),light=new Mesh(),halo=new Mesh(),moon=new Mesh();
  Mesh detached;
  Pose pose=new Pose(0,0,0,0),soul;final List<Fragment> fragments=new ArrayList<>();
  Scan scan;
  Frame result(String texture,int phase){return new Frame(b,g,p,light,halo,moon,detached,texture,phase,phase==2||phase==3,pose,soul,List.copyOf(fragments),scan);}
  void flare(V at,double size,int rgb,double intensity){
   if(intensity<=.001||size<=.001)return;
   light.spark(at,size*.65,color(rgb,intensity));halo.halo(at,size*3.4,color(rgb,intensity*.72));
  }
 }
 static Frame sample(String id,double t,long seed,Timeline.Detail q,boolean reduce,float clearance,PlayerSkin skin,int parts){
  return switch(id){
   case "death.star_disintegration"->stars(t,seed,q,skin,parts);
   case "death.void_consumption"->voidDeath(t,seed,q,clearance,skin,parts);
   case "death.crystallization"->crystal(t,seed,q,clearance,skin,parts);
   case "death.lunar_ascension"->lunar(t,seed,q,clearance,skin,parts);
   case "death.reality_error"->glitch(t,seed,q,reduce,skin,parts);
   case "join.silk_weaving","join.void_awakening","join.falling_star","join.blossom","join.sands_of_time"->ArrivalTimeline.sample(id,t,seed,q,reduce,clearance,skin,parts);
   default->new Layer(q).result("white",0);
  };
 }
 private static List<Surface> base(List<Surface> fs){return fs.stream().filter(f->f.mask()==0).toList();}
 private static int pick(long seed,int i,int n){return Math.min(n-1,(int)(rand(seed,i,8)*n));}
 private static V surfacePoint(Surface f,long seed,int i){double u=rand(seed,i,9),v=rand(seed,i,10);return f.vertices()[0].lerp(f.vertices()[1],u).lerp(f.vertices()[3].lerp(f.vertices()[2],u),v);}
 private static V surfacePoint(List<Surface> faces,long seed,int i){return surfacePoint(faces.get(pick(seed,i,faces.size())),seed,i);}
 private static double TAU=Math.PI*2;
 private static V polar(double angle,double radius,double y){return v(Math.cos(angle)*radius,y,Math.sin(angle)*radius);}
 private static int alpha(int rgb,double a){return color(rgb,a);}
 private static V bezier(V a,V b,V c,V d,double u){double z=1-u;return a.mul(z*z*z).add(b.mul(3*z*z*u)).add(c.mul(3*z*u*u)).add(d.mul(u*u*u));}
 // 1. A recognisable star-chart becomes an illuminated celestial volume, then an organized orbital collapse.
 static double starBreak(double t){return smooth(1.48,2.48,t);}
 static Frame stars(double t,long seed,Timeline.Detail q,PlayerSkin skin,int parts){
  var l=new Layer(q);var pose=new Pose(Choreography.sample("death.star_disintegration",t).heldArms(q.hands(),1-smooth(.04,.62,t)));l.pose=pose;var all=surfaces(skin,parts,pose);var base=base(all);
  double awaken=smooth(0,.6,t),dissolve=smooth(.55,1.5,t),burst=smooth(1.5,2.5,t),after=1-smooth(2.5,4,t);
  int phase=t<.6?0:t<1.5?1:t<2.5?2:3;
  for(var f:all){
   masked(l.b,l.p,f,pt->{
    double threshold=.56+.16*Math.sin(pt.x()*8+pt.y()*5+pt.z()*7)+.20*pt.y()/2;
    return smooth(threshold,threshold+.58,t);
   },1-starBreak(t),0xd0deff,t*.034);
  }
  int count=q.count(32,56,90);V[] points=new V[count];
  for(int i=0;i<count;i++){
   Surface face=base.get(pick(seed,i,base.size()));V at=surfacePoint(face,seed,i).add(normal(face).mul(.013));
   double a=rand(seed,i,1)*TAU+t*(1.3+rand(seed,i,2)*1.6),r=(.48+rand(seed,i,3)*1.13)*burst;
   V orbit=polar(a,r,.93+(rand(seed,i,4)-.5)*1.5*burst+.67*(1-after));
   points[i]=at.lerp(orbit,burst);
   double k=smooth(.05,.58,t-rand(seed,i,5)*.24)*after;
   int rgb=i%5==0?0xf2f4ff:i%3==0?0xbea3ff:0x8be7ff;
   double size=(.018+rand(seed,i,6)*.032)*(1+.4*burst);
   l.flare(points[i],size,rgb,k);
  }
  // A travelling seven-star asterism anchored to the pose. Loose points take over after lift-off.
  V previous=null;
  int[] constellation={10,8,1,7,0,4,1};
  for(int j=0;j<constellation.length;j++){
   double onset=.18+.115*j,light=smooth(onset,onset+.30,t)*after;
   V source=pose.point(constellation[j]).add(v(0,constellation[j]==0?.24:.05,constellation[j]==0?.30:.20));
   double theta=j*2.39+t*.88;
   V node=source.lerp(polar(theta,.73+j*.092,1.08+.48*Math.sin(theta*.8)),burst);
   l.flare(node,(j==4?.125:.072)*light,j%2==0?0xc1f8ff:0xf8caff,light);
   if(previous!=null&&light>.01){
    V tip=previous.lerp(node,smooth(onset,onset+.3,t));
    l.light.line(previous,tip,.010*light,alpha(0x99ecff,light*(1-.73*burst)));
   }
   previous=node;
  }
  if(burst<.96){
   // A stable nearest-neighbour constellation, limited edges and no long lines through the model.
   for(int i=0;i<count;i++){
    int near=-1;double best=.1024;
    for(int j=i+1;j<count;j++){double dx=points[i].x()-points[j].x(),dy=points[i].y()-points[j].y(),dz=points[i].z()-points[j].z();double dist=dx*dx+dy*dy+dz*dz;if(dist<best){near=j;best=dist;}}
    if(near>=0&&rand(seed,i,7)>burst*.85)l.light.line(points[i],points[near],.0045,alpha(0xc7edff,awaken*(1-burst)*.82));
   }
  }
  if(burst>.01){
   // Larger, slow guide stars remain legible on a bright floor.
   for(int k=0;k<6;k++){
    double theta=k*TAU/6+t*(.92+.19*(k%2));
    V node=polar(theta,(.42+.15*k)*burst,.92+.54*Math.sin(theta*2)+.32*(1-after));
    double size=.115*after*burst;
    l.g.authored("star",node,v(size,size*1.7,size),v(.27,theta,.18),alpha(0x6092cf,after*burst));
    l.flare(node,size*.70,0xedfcff,after*burst);
   }
  }
  if(t>1.48&&t<4){
   l.detached=new Mesh();l.detached.compact=q.crowd();
   var pieces=volumes(skin,q.quality());double f=starBreak(t);int n=pieces.size();
   for(int i=0;i<n;i++){
    var piece=pieces.get(i);V start=piece.center();double a=rand(seed,i,3)*TAU+t*(1.4+rand(seed,i,2));
    V target=polar(a,(.6+rand(seed,i,0)*.97)*f,1.0+(rand(seed,i,4)-.5)*1.5+.65*(1-after));
    V at=start.lerp(target,f);double shrink=(1-.76*f)*after;
    V twist=randomVec(seed,i+100).mul(t*f*.95),offset=at.sub(start);
    volume(l.detached,l.g,piece,offset,twist,shrink,f*after,0xcbe6ff,0x34366e,0);l.fragments.add(new Fragment(piece,offset,twist,shrink,f*after));
    if(i%2==0){l.flare(at,.024*after,0xe3ddff,f*after*.8);l.light.line(at,at.lerp(target.add(polar(a+.25,.2,.13)),.7),.006,alpha(0xd0f1ff,f*after*.55));}
   }
  }
  double core=Choreography.sample("death.star_disintegration",t).get("effect_primary_scale").x();
  if(core>.001){
   l.flare(v(0,1.05+.30*(1-after),0),.26*core,0xe4f7ff,core);
   l.g.authored("star",v(0,1.05,0),v(.18,.38,.18).mul(core),v(.6,t*2.1,.35),alpha(0xf5fbff,core));
   l.light.sphere(v(0,1.14,0),.085*core,7,12,alpha(0xffffff,core));
   for(int i=0;i<3;i++){
    var path=new ArrayList<V>();double[] radii=new double[25];Arrays.fill(radii,.006);
    for(int j=0;j<25;j++){double a=j*TAU/24+t*(i%2==0?.7:-.7);path.add(polar(a,(.34+.36*i)*burst,0).rotZ((i-1)*.54).add(v(0,1.03,0)));}
    l.light.tube(path,radii,4,alpha(i==1?0xd3a8ff:0xa4eaff,core*.52));
   }
  }
  return l.result("cosmic",phase);
 }
 // 2. The living pool has a viscous edge; each separate tapered strand reaches and locks onto a different bone.
 static Frame voidDeath(double t,long seed,Timeline.Detail q,float clearance,PlayerSkin skin,int parts){
  var l=new Layer(q);
  double grasp=smooth(.5,1.5,t),resist=smooth(1.3,1.63,t)*(1-smooth(2.35,2.67,t)),swallow=smooth(2.5,3.5,t),pull=smooth(3.48,3.88,t);
  double lift=Math.min(.67,Math.max(.08,clearance-1.7))*grasp*(1-pull)-1.7*pull;
  var pose=new Pose(Choreography.sample("death.void_consumption",t).heldArms(q.hands(),1-smooth(.04,.62,t)).clearance(Math.min(1,Math.max(0,(clearance-1.95)/.67))));l.pose=pose;
  var all=surfaces(skin,parts,pose);int phase=t<.5?0:t<1.5?1:t<2.5?2:t<3.5?3:4;
  V[] attachments={pose.point(4),pose.point(7),pose.point(9),pose.point(12),pose.point(1).add(v(0,.43,.12)),pose.point(1).add(v(0,.17,-.14)),pose.point(2),pose.point(5)};
  int i=0;
  java.util.function.ToDoubleFunction<V> engulf=pt->{
    double near=3;for(V at:attachments)near=Math.min(near,at.sub(pt).len());
    double threshold=2.52+near*.47+.075*Math.sin(pt.x()*12+pt.y()*9+pt.z()*5);
    return smooth(threshold,threshold+.36,t);
  };
  for(var f:all){
   masked(l.b,l.p,f,engulf,1-pull,0xa99bcf,t*.053);
   double dark=engulf.applyAsDouble(f.center());
   if(f.mask()==0&&dark>.1){
    V n=normal(f);
    // Cold reflected light from the pool across the submerged skin.
    double edge=.16+.25*Math.abs(n.x())+.10*Math.max(0,-n.y());
    double pulse=.85+.15*Math.cos(t*4+f.center().y()*3.5);
    CinematicArt.voidReflection(l.light,f.vertices(),n,f.bone(),pose,t,edge*pulse,smooth(.10,.93,dark)*(1-pull),false);
   }
   if(f.mask()==0&&dark>.08&&dark<.95){
    double intensity=Math.sin(dark*Math.PI)*(1-pull);V a=f.vertices()[0],b=f.vertices()[1];
    l.light.line(a,b,.0045,alpha(0xf5ecff,intensity*.83));
    if(intensity>.65&&i++%3==0)l.flare(f.center(),.016,0xe6d2ff,intensity*.66);
   }
  }
  double spread=Choreography.sample("death.void_consumption",t).get("effect_primary_scale").x();
  l.g.pond(v(0,.005,0),1.25*spread,t,5,56,alpha(0x311c48,1));
  // Secondary surface skins form ripples with irregular, moving boundaries; not a flat perfect disk.
  for(i=0;i<4;i++){
   double rr=(.33+.2*i+.08*Math.sin(t*4+i))*spread;
   var path=new ArrayList<V>();double[] rad=new double[37];Arrays.fill(rad,.013);
   for(int n=0;n<=36;n++){double a=n*TAU/36;path.add(polar(a,rr*(1+.13*Math.sin(a*6+t*2+i)),.036+.012*Math.sin(a*4+t*5)));}
   l.g.tube(path,rad,5,alpha(0x76618f,spread*.74*(1-i*.16)));
  }
  int count=q.count(4,6,8),steps=q.count(13,21,30),sides=q.count(6,9,12);
  for(i=0;i<count;i++){
    double a=TAU*i/count+rand(seed,i,0)*.55;
    double grow=smooth(.43+.085*i,1.18+.055*i,t);
    if(grow<.002)continue;
    V anchor=attachments[i%attachments.length];V first=polar(a,.96+rand(seed,i,1)*.2,.032);
    V outside=polar(a+.35,.93,.20+anchor.y()*.35),approach=anchor.add(polar(a+1.2,.48,.11));
    var full=new ArrayList<V>();double[] radii=new double[steps+1];
    for(int j=0;j<=steps;j++){
     double u=j/(double)steps;double visible=u*grow;
     V point;
     if(visible<.64){
      double z=visible/.64;point=bezier(first,outside,approach,anchor.add(polar(a+.70,.27,.02)),z);
     }else{
      // Lock around the bone, tapering to a contact point. Natural variation in winding and time.
      double z=(visible-.64)/.36,turn=a+.70+z*(1.7+(i%3)*.63);double r=.27*(1-z)+.09*z;
      point=anchor.add(polar(turn,r,.02+.12*Math.sin(Math.PI*z)));
     }
     double recoil=Choreography.secondary(i,Math.max(0,t-1.2));V wobble=polar(a+Math.PI*.5,(.025*Math.sin(t*9-u*7+i)+.12*recoil)*Math.sin(Math.PI*u)*(1-grasp*.45),.018*Math.sin(t*6+i+u*3));
     full.add(point.add(wobble).lerp(v(0,.005,0),pull*.72));
     radii[j]=(.018+.105*Math.pow(1-u,1.48))*(.8+rand(seed,i,2)*.4)*grow*(1-.72*pull);
    }
    l.g.tube(full,radii,sides,alpha(i%2==0?0x7d4893:0x58376d,spread));
    if(q.quality()!=Preferences.Quality.LOW){
     var edge=new ArrayList<V>();double[] sheen=new double[full.size()];
     for(int j=0;j<full.size();j++){V current=full.get(j);edge.add(current.add(v(radii[j]*.78,radii[j]*.25,radii[j]*.70)));double u=j/(double)steps;
      sheen[j]=grow*(1-pull)*(.003+.011*(1-u)+.008*Math.pow(.5+.5*Math.cos(t*6-8*u-i),4));}
     l.light.tube(edge,sheen,5,alpha(0xc0adff,spread*.93));
     double bead=smooth(.52+i*.085,1.68+i*.055,t);
     if(bead>0&&bead<1)l.flare(CinematicArt.along(edge,bead),.05,0xe3edff,Math.sin(Math.PI*bead));
    }
    if(i%2==0&&t<3.54&&grow>.25){
     double limb=smooth(.25,.68,grow)*(1-smooth(3.07,3.54,t));
     V from=full.get(steps/3),end=from.add(polar(a-.8,.26*limb,.20*limb*Math.sin(t*6+i)));
     var branch=new ArrayList<V>();for(int j=0;j<8;j++)branch.add(from.lerp(end,j/7d).add(v(0,.1*limb*Math.sin(j*Math.PI/7),0)));
     double[] widths={.036,.026,.022,.017,.012,.009,.004,.001};l.g.tube(branch,widths,6,alpha(0x423458,spread*limb));
    }
  }
  int drops=q.count(12,24,38);
  for(i=0;i<drops;i++){
   double a=rand(seed,i,1)*TAU,progress=(t*.82+rand(seed,i,2))%1,r=(.38+rand(seed,i,3)*.88)*spread;
   V at=polar(a,r,.018+Math.sin(progress*Math.PI)*(.12+rand(seed,i,6)*.35));
   if(t>3.5)at=at.mul(spread);
   double size=.045*(.5+rand(seed,i,4))*spread; l.g.authored("tear",at,v(size,size*1.4,size),v(.2*i,a,0),alpha(0x281735,spread*(1-progress)));
  }
  return l.result("void",phase);
 }
 // 3. Crystal grows directionally from contact points and forms sharp, transparent-thickness clustered facets.
 // SceneRuntime passes the last open quarter-block. Reserve room for the
 // crown and redirect the two shoulder prisms sideways before shortening them.
 static V shoulderRotation(int side,double room,V rotation){
  double low=1-smooth(1.75,2.65,room);
  return rotation.lerp(v(.12,0,side==0?1.04:-.93),low);
 }
 static double gemLength(double height,double size,V rotation,float room){
  V axis=v(0,1,0).rotX(rotation.x()).rotY(rotation.y()).rotZ(rotation.z());
  double available=(room+.25)/.9375-height-.055;
  return Math.clamp(available/Math.max(.18,axis.y()),0,size*1.65);
 }
 static Frame crystal(double t,long seed,Timeline.Detail q,float clearance,PlayerSkin skin,int parts){
  var l=new Layer(q);var pose=new Pose(Choreography.sample("death.crystallization",t).heldArms(q.hands(),1-smooth(.04,.62,t)));l.pose=pose;var all=surfaces(skin,parts,pose);var base=base(all);
  double shatter=smooth(2.60,3.16,t),fade=1-smooth(3.55,5,t),charge=smooth(1.8,2.58,t);
  int phase=t<.7?0:t<1.8?1:t<2.6?2:t<3.2?3:4;int i=0;
  java.util.function.ToDoubleFunction<V> crystalMask=pt->{
   double gate=Math.clamp(pt.y()/1.9,0,1)*.92+.065*Math.sin(pt.x()*8+pt.z()*11+pt.y()*6);
   return smooth(gate,gate+.68,t);
  };
  for(var f:all){
   double c=crystalMask.applyAsDouble(f.center());
   int rgb=mix(0xc1a0ef,0xd3f6ff,Math.clamp(charge*.53+.18*Math.sin(t*5+f.center().y()*7),0,1));
   masked(l.b,l.p,f,crystalMask,1-shatter,rgb,0);
   if(c>.22&&c<.84&&f.mask()==0){V a=f.vertices()[0],b=f.vertices()[2];l.light.line(a,b,.0035,alpha(0xc3e7ff,Math.sin(Math.PI*c)*(1-shatter)*.7));}
   if(charge>.1&&f.mask()==0&&rand(seed,i++,4)>.72){
    V a=f.vertices()[0],b=f.vertices()[2],c1=a.lerp(b,.42).add(normal(f).mul(.009)).add(v(.018,0,0));
    l.g.line(a,c1,.009+charge*.005,alpha(0x41346d,charge*(1-shatter)));
    l.light.line(a,c1,.004+charge*.005,alpha(0xe9c7ff,charge*(1-shatter)));l.light.line(c1,b,.004,alpha(0xa6ebff,charge*(1-shatter)));
   }
  }
  double authoredScale=Choreography.sample("death.crystallization",t).get("effect_primary_scale").x();
  // One offset vein climbs diagonally, with smaller, delayed daughter crystals.
  for(int j=0;j<q.count(6,10,14);j++){
   double u=j/(q.count(6,10,14)-1d),azimuth=1.36+u*3.9;
   V at=polar(azimuth,.16+.038*Math.cos(j),.13+u*1.40);
   double g=smooth(.10+u*.88,.82+u*.90,t)*(1-shatter);
   double height=(.22+.25*rand(seed,j,88)+(j==8?.21:0))*g;
   if(height<.004)continue;
   V rot=v(.43*Math.sin(azimuth),0,-.55*Math.cos(azimuth));
   V tip=at.add(v(0,height,0).rotX(rot.x()).rotZ(rot.z()));
   l.g.gem(l.light,"amethyst",at,v(.68,1,.62).mul(height),rot,j%3==0?0xc5fcff:0xb28afa,g,t*2.5-u);
   double glint=Math.exp(-Math.pow((t-1.42-.76*u)/.16,2))*g;
   l.light.line(at.lerp(tip,.60),tip,.008+.01*glint,alpha(0xfaf2ff,.45*g+.55*glint));
   l.flare(tip,.084*glint,0xffedff,glint);
  }
  int count=q.count(16,32,52);
  // Explicit major silhouettes: shoulders, spine and thighs; smaller roots on surface.
  V[] majors={v(-.31,1.42,.02),v(.31,1.42,.02),v(.03,1.31,-.13),v(-.19,.89,-.13),v(.19,.94,-.13),v(-.14,.36,.05),v(.14,.30,.02),v(.02,.72,-.14)};
  for(i=0;i<count;i++){
   Surface f=base.get(pick(seed,i,base.size()));
   V location=i<majors.length?majors[i]:surfacePoint(f,seed,i);
   double gate=.16+location.y()*.42+rand(seed,i,2)*.15,grow=smooth(gate,gate+.55,t);
   double size=(i==0?.53:i==1?.395:i<majors.length?.34+.18*rand(seed,i,3):.06+.15*rand(seed,i,3))*grow*(1-shatter)*Math.min(1.0,.12+authoredScale*1.35);
   V n=i<majors.length?location.sub(v(0,location.y()-.22,0)).norm():normal(f);
   // Bias upward: sharply angled facets, not identical horizontal studs.
   V dir=n.add(v(0,.70,0)).norm(),rot=v(Math.atan2(dir.z(),Math.max(.06,dir.y())),rand(seed,i,8)*.55,-Math.atan2(dir.x(),Math.max(.06,dir.y())));
   int rgb=i%4==0?0xb7faff:i%3==0?0xdebcff:0xae85ed;
   if(size>.002){
    if(i<2)rot=shoulderRotation(i,clearance,rot);
    double length=gemLength(location.y(),size,rot,clearance);
    if(length<.015)continue;
    V scale=v(Math.min(size*1.04,length*.73),length,Math.min(size*.94,length*.66));
    l.g.gem(l.light,i%2==0?"amethyst":"crystal",location,scale,rot,rgb,.98*(1-shatter),t*2.5-location.y());
    V tip=location.add(v(0,length,0).rotX(rot.x()).rotY(rot.y()).rotZ(rot.z()));
    l.light.line(location.lerp(tip,.33),tip,.005,alpha(0xe5dcff,grow*(.36+charge*.44)*(1-shatter)));
    if(i<majors.length||i%7==0)l.flare(tip,.039*grow,0xd7eeff,grow*(1-shatter)*(.36+.60*charge));
   }
  }
  if(shatter<.9&&t>.8){double pulse=(.5+.5*Math.sin(t*(4+8*charge)));l.halo.halo(v(0,1.06,0),(.20+.23*charge)*(1-shatter),alpha(0xe3beff,(.20+pulse*.4)*(1-shatter)));if(charge>.1)l.flare(v(0,1.06,0),(.07+.075*charge)*(1-shatter),0xe3beff,charge*.72*(1-shatter));}
  if(t>=2.6){
   double dt=t-2.6;
   var pieces=volumes(skin,q.quality());int n=Math.min(pieces.size(),q.count(11,26,44));
   for(i=0;i<n;i++){
    var piece=pieces.get((int)((long)i*pieces.size()/n));
    V at=piece.center(),velocity=randomVec(seed,i).mul(1.85).add(v(0,1.25,0));
    double y=at.y()+velocity.y()*dt-3*dt*dt;
    if(y<piece.half().y())y=shardHeight(at.y(),piece.half().y(),velocity.y(),dt);
    // Leave space for both pointed ends under a low ceiling.
    if(clearance<3){
     double ceiling=Math.max(at.y(),(clearance+.25)/.9375-.30);
     if(y>ceiling)y=ceiling-.28*(y-ceiling);
    }
    V pos=v(at.x()+velocity.x()*Math.min(dt,1.05),y,at.z()+velocity.z()*Math.min(dt,1.05));
    double op=fade*smooth(2.60,2.84,t);
    V twist=randomVec(seed,i+100).mul(dt*4.2),offset=pos.sub(at);
    // The statue fractures into irregular, double-terminated crystal prisms, not skin-mapped cubes.
    double length=(.18+.34*rand(seed,i,11))*fade, width=length*(.56+.38*rand(seed,i,13));
    String shard="crystal_shard_"+(i%3);
    V scale=v(width,length,width*(.76+.34*rand(seed,i,15)));
    int shardRgb=i%5==0?0xc7f6ff:i%3==0?0xd7b5ff:0x9d8de2;
    l.g.shard(l.light,shard,pos,scale,twist,shardRgb,op,t*1.35+.7*i);
    V spine=v(0,.43*length,0).rotX(twist.x()).rotY(twist.y()).rotZ(twist.z());
    l.light.line(pos,pos.add(spine),.008*fade,alpha(0xe7eeff,op*.65));
    if(i%4==0)l.flare(pos,.039*fade,0xe0cfff,op*.64);
   }
   int needles=q.count(5,8,14);
   for(i=0;i<needles;i++){
    V at=surfacePoint(base,seed+29,i),vel=randomVec(seed,i+100).mul(1.6).add(v(0,1.5,0));
    V pos=v(at.x()+vel.x()*Math.min(dt,1),Math.max(.05,at.y()+vel.y()*dt-2.9*dt*dt),at.z()+vel.z()*Math.min(dt,1));
    double sz=(.09+.17*rand(seed,i,4))*fade;l.g.authored("crystal",pos,v(sz*.75,sz*1.35,sz*.75),randomVec(seed,i+330).mul(dt*4),alpha(i%3==0?0xbffbff:0xaa86e9,fade*shatter));
   }
   int dust=q.count(18,36,70);
   for(i=0;i<dust;i++){double a=rand(seed,i+count,2)*TAU;V p=polar(a,(.4+rand(seed,i+count,3)*1.7)*shatter,.05+.35*rand(seed,i,8)+.5*(1-fade));l.flare(p,.016*fade,0xb6dcff,fade*.65*shatter);}
  }
  return l.result("crystal",phase);
 }
 static double shardHeight(double initial,double floor,double vy,double t){
  double impact=(vy+Math.sqrt(vy*vy+12*Math.max(0,initial-floor)))/6;
  if(t<=impact)return initial+vy*t-3*t*t;
  double after=t-impact;
  return floor+Math.max(0,(6*impact-vy)*.34*after-3*after*after);
 }
 // 4. Soul and native body separate; nested lunar sigils, tether and volumetric traced light.
 static Frame lunar(double t,long seed,Timeline.Detail q,float clearance,PlayerSkin skin,int parts){
  var l=new Layer(q);double rise=smooth(.7,2.95,t),unite=smooth(3,3.72,t),end=1-smooth(3.7,4.5,t);
  double moonY=Math.min(3.54,Math.max(.85,clearance-.44)),height=Math.max(.04,moonY-2.31);
  int phase=t<.7?0:t<1.6?1:t<3?2:3;
  l.pose=new Pose(Choreography.sample("death.lunar_ascension",t).heldArms(q.hands(),1-smooth(.04,.62,t)));var physical=surfaces(skin,parts,l.pose);
  for(var f:physical){masked(l.b,l.p,f,pt->smooth(1.60+pt.y()*.48,2.12+pt.y()*.48,t),1-smooth(2.75,3.14,t),0xacd9ff,t*.025);}
  double low=1-smooth(2.06,3.54,clearance),side=1.09*low;
  double drift=.64*Math.sin(Math.PI*rise)+side*.65*rise;
  var tracks=new HashMap<>(Choreography.sample("lunar.soul",t).height(height).tracks());
  tracks.compute("root_position",(key,position)->position.add(v(drift,0,-.32*drift)));
  l.soul=new Pose(new Choreography.Sample(tracks));var soul=surfaces(skin,parts,l.soul);double a=smooth(.72,1.52,t)*(1-unite);
  for(var raw:soul){
   var center=l.soul.point(1).add(v(0,.30,0));var f=deform(raw,center,v(side-center.x(),moonY-center.y(),-center.z()).mul(unite),(1-.24*rise)*(1-.98*unite));
   if(f.mask()==0){
    V n=normal(f);
    material(l.p,f,0xa9dfff,a*.72,t*.025,n.mul(.002));
    colored(l.light,f,0xadebff,a*(.19+.23*Math.abs(n.x())),n.mul(.005));
   }
   if(f.mask()==0&&Math.abs(normal(f).y())<.2)l.light.line(f.vertices()[0],f.vertices()[1],.007,alpha(0xd8f4ff,a*.76));
  }
  double seal=smooth(0,.7,t)*end,rr=1.06*seal;
  if(!q.crowd())l.g.authored("seal",v(0,.024,0),v(.86*seal,.09,.86*seal),v(0,t*.34,0),alpha(0x7ca9d9,.62*seal));
  for(int i=0;i<3;i+=q.crowd()?2:1){
   double radius=(.61+i*.23)*seal;var track=new ArrayList<V>();double[] radii=new double[49];Arrays.fill(radii,.009);
   for(int j=0;j<=48;j++)track.add(polar(j*TAU/48+t*(i%2==0?.33:-.38),radius,.039+i*.007));
   l.light.tube(track,radii,5,alpha(i==1?0x9bcfff:0xe2f0ff,seal*.86));
   for(int j=0;j<12;j+=q.crowd()?2:1){
    double theta=j*TAU/12+t*(i%2==0?.6:-.43);
    V p=polar(theta,radius,.054+i*.007),o=polar(theta+.04,radius+.042,.054+i*.007);
    l.light.line(p,o,.008,alpha(0xe2efff,seal*.93));
   }
  }
  V lunar=v(side,moonY,0);double moonAlpha=Choreography.sample("death.lunar_ascension",t).get("effect_primary_scale").x();
  if(moonAlpha>.01){
   if(!q.crowd())l.light.authored("moon",lunar,v(.936,.936,1.128).mul(moonAlpha),v(0,.30*Math.sin(t*1.15),-.28+.10*rise),alpha(0xbde2ff,.46*moonAlpha));
   l.g.authored("moon",lunar,v(.93,.93,1.12).mul(moonAlpha),v(0,.30*Math.sin(t*1.15),-.28+.10*rise),alpha(0xe5f2ff,moonAlpha));
   l.halo.halo(lunar,.53*moonAlpha,alpha(0x91cfff,.23*moonAlpha));
   // The crescent silhouette stays open: no circular ring or solid sphere fills its cutout.
   for(int i=0;i<6;i+=q.crowd()?2:1){
    var ray=new ArrayList<V>();double[] widths=new double[15];
    for(int k=0;k<15;k++){
     double u=k/14d,theta=i*TAU/6+t*.36+u*.48;
     ray.add(polar(theta,(.62+.23*Math.sin(theta))*(1-u),.07+(moonY-.07)*u).add(v(side*u,0,0)));
     widths[k]=.006*(.12+Math.sin(Math.PI*u));
    }
    l.light.tube(ray,widths,4,alpha(0xbde9ff,moonAlpha*.47));
   }
  }
  if(t>.7&&t<2.85){
   var thread=new ArrayList<V>();double[] widths=new double[25];Arrays.fill(widths,.010*(1-smooth(2.25,2.85,t)));
   for(int j=0;j<25;j++){double u=j/24d;thread.add(v(drift*u+.11*Math.sin(u*TAU+t*3)*Math.sin(u*Math.PI),1.0+height*rise*u,.14*Math.sin(u*Math.PI)));}
   l.light.tube(thread,widths,6,alpha(0xedf8ff,a*.8));
  }
  if(unite>0){V at=v(side*.65,1+height,0).lerp(lunar,unite);l.flare(at,.105*end,0xf3fdff,end*.85*unite);}
  int n=q.count(18,40,68);
  for(int i=0;i<n;i++){
   double theta=rand(seed,i,2)*TAU+t*(.8+rand(seed,i,1)*.5);
   double y=(rand(seed,i,3)*1.8+t*.43)%1.8+height*rise*.6;
   V at=polar(theta,.35+rand(seed,i,4)*.51,Math.min(moonY,y)).add(v(side*smooth(.25,moonY,y),0,0));
   l.flare(at,.015+.015*rand(seed,i,9),i%3==0?0xffffff:0xa9dbff,seal*end*.76);
  }
  return l.result("soul",phase);
 }
 // The skin and the outer armour use one displacement per scan band. The
 // material remains the item's own texture; only the offset fringe is emissive.
 record Scan(double t,long seed,boolean reduce){
  static final double HEIGHT=2/16d;
  void render(List<Surface> surfaces,Mesh material,Mesh fringe,int rgb,boolean armor){
   double breakage=smooth(.46,1.3,t);
   int step=(int)(t*(reduce?3:9));
   for(var slice:slices(surfaces,HEIGHT)){
    int band=slice.band();V center=v(0,(band+.5)*HEIGHT,0);
    double k=rand(seed,band,6),pulse=reduce?.4:.75+.25*Math.sin(step*.85+band);
    V jitter=v((rand(seed+step*71L,band,0)-.5)*.38,(rand(seed+step*71L,band,1)-.5)*.031,(rand(seed+step*71L,band,2)-.5)*.14).mul(breakage*pulse);
    V rotation=v(.025*Math.sin(t*6+band),.1*(k-.5)*breakage,.075*(k-.5)*breakage);
    double opacity=(1-smooth(1.3,1.60,t))*(reduce?1:.88+.12*rand(seed+step,band,4));
    float shift=armor?0:(float)((rand(seed+step,band,9)-.5)*.036*breakage);
    drawPoly(material,slice.face(),center,jitter,rotation,1-.03*breakage,rgb,opacity,shift);
    if(!reduce)drawPoly(fringe,slice.face(),center,jitter.add(v(.021*(band%2==0?1:-1),0,0)),rotation,1,band%2==0?0x67e7ff:0xf778c8,opacity*(armor?.12:.18),0);
   }
  }
 }
 // 5. Stable horizontal portions diverge; UV-preserving volumetric parts and local colour-separated geometry.
 static Frame glitch(double t,long seed,Timeline.Detail q,boolean reduce,PlayerSkin skin,int parts){
  var l=new Layer(q);l.pose=new Pose(Choreography.sample("death.reality_error",t).heldArms(q.hands(),1-smooth(.04,.62,t)));var all=surfaces(skin,parts,l.pose);var base=base(all);
  double fragment=smooth(1.3,2.4,t),collapse=smooth(2.4,3.2,t),end=1-smooth(3.2,4,t);
  int phase=t<.5?0:t<1.3?1:t<2.4?2:t<3.2?3:4;int step=(int)(t*(reduce?3:9)),i=0;
  // Broken scan edges sweep up once. Reduced motion keeps a single steady readout.
  double scan=smooth(.02,1.42,t),intensity=smooth(0,.23,t)*(1-smooth(1.09,1.68,t));
  for(int strip=0;strip<(reduce?1:3)&&intensity>.001;strip++){
   double y=.075+scan*1.93-strip*.085;
   double span=(.47+.19*Math.sin(Math.PI*scan))*intensity;
   int edge=strip==0?0x79faff:0xff69ae;
   for(int side:new int[]{-1,1}){
    V from=v(-span,y,.30*side),to=v(span,y,.30*side);
    l.light.line(from,to,strip==0?.017:.006,alpha(edge,intensity*(strip==0?.94:.52)));
    l.flare(side<0?from:to,.034,edge,intensity);
   }
  }
  if(t<.50){
   double energy=smooth(.01,.48,t);
   for(var f:all){
    skin(l.b,f,1,0xffffff,ZERO,0);
    if(f.mask()==0){colored(l.light,f,0xef54c3,energy*.24,v(-.025,0,0));colored(l.light,f,0x58dcff,energy*.24,v(.025,0,0));}
   }
  }else if(t<1.60){
   l.scan=new Scan(t,seed,reduce);
   l.scan.render(all,l.b,l.light,0xffffff,false);
  }
  if(t>=1.3&&t<3.2){
   var pieces=volumes(skin,q.quality());
   for(i=0;i<pieces.size();i++){
    var piece=pieces.get(i);V pos=randomVec(seed,i).mul(fragment*.94).add(v(0,.16*fragment,0));
    if(!reduce)pos=pos.add(randomVec(seed+step*7L,i).mul(.048*fragment));
    V offset=pos.lerp(v(0,1,0).sub(piece.center()),collapse);
    V rotation=randomVec(seed,i+60).mul(fragment*2.3*(1-collapse));
    double op=smooth(1.3,1.55,t)*(1-collapse),size=1-collapse*.95;
    volume(l.b,l.g,piece,offset,rotation,size,op,0xffffff,i%2==0?0x1c4152:0x462337,0);l.fragments.add(new Fragment(piece,offset,rotation,size,op));
    if(i%5==0){l.flare(piece.center().add(offset),.024*(1-collapse),i%2==0?0x59dbff:0xff72cf,fragment*(1-collapse)*.7);}
   }
   int rifts=q.count(3,5,9);
   for(i=0;i<rifts;i++){
    V at=randomVec(seed,i+100).mul(.82).add(v(0,1.0,0));double len=.18+rand(seed,i,6)*.32,span=.026+rand(seed,i,8)*.045;
    V va=at.add(v(-len,.028,0)),vb=at.add(v(-len*.3,-.044,span)),vc=at.add(v(len*.27,.048,-span)),vd=at.add(v(len,-.015,0));
    l.g.quad(va,vb,vc,vd,alpha(0x090712,.9*fragment*(1-collapse)));
    l.light.line(va,vb,.016,alpha(0x55deff,fragment*(1-collapse)*.9));l.light.line(vc,vd,.016,alpha(0xfc65cb,fragment*(1-collapse)*.9));
   }
  }
  if(t>=2.4){
   V keyed=Choreography.sample("death.reality_error",t).get("effect_primary_scale");double k=keyed.x(),s=.23*k,flatten=Math.max(.012,keyed.y()/Math.max(.001,keyed.x())),shrink=1-smooth(3.5,4,t);
   V center=v(0,1,0),rotation=v(.26*(1-flatten),t*(reduce?.12:.61),.10*Math.sin(t*6));
   V half=v(s*shrink,s*Math.max(.012,flatten)*shrink,s*shrink);
   l.g.box(center,half,rotation,alpha(0x211836,end));
   V[] verts=new V[8];for(int j=0;j<8;j++)verts[j]=v((j&1)==0?-half.x():half.x(),(j&2)==0?-half.y():half.y(),(j&4)==0?-half.z():half.z()).rotX(rotation.x()).rotY(rotation.y()).rotZ(rotation.z()).add(center);
   for(int j=0;j<8;j++)for(int bit=1;bit<=4;bit*=2)if((j&bit)==0)l.light.line(verts[j],verts[j|bit],.018*shrink,alpha((j+bit)%2==0?0x65e9ff:0xfe6ebc,end));
   double snap=smooth(3.10,3.52,t)*end;
   V beam=v(.83*snap,0,0);
   for(int side:new int[]{-1,1}){
    V edge=center.add(v(side*(.29+.57*(1-snap)),.032*side,0));
    l.light.line(edge,edge.add(v(-side*.28*snap,0,0)),.019*snap,alpha(side==1?0x65e9ff:0xfe6ebc,snap));
   }
   if(snap>.001)l.light.line(center.sub(beam),center.add(beam),.012*snap,alpha(0xc2faff,snap));
   l.flare(center,.14*snap,0xddefff,snap);
  }
  return l.result("white",phase);
 }
}
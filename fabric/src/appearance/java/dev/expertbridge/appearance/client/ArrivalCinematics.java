package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.Preferences;
import net.minecraft.world.entity.player.PlayerSkin;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.BodyMesh.*;
import static dev.expertbridge.appearance.client.ArrivalTimeline.*;
import dev.expertbridge.appearance.client.Geometry.V;
import dev.expertbridge.appearance.client.Geometry.Mesh;

/** A new pair of arrivals: energy becomes a player, and a living bloom opens around one.
 * Every object has a material, duration and continuous trajectory. No animated billboards. */
final class ArrivalCinematics {
 private ArrivalCinematics(){}
 static double unit(double x){return Math.clamp(x,0,1);}
 static double ease(double x){x=unit(x);return x*x*(3-2*x);}
 static double grow(double begin,double finish,double t){return smooth(begin,finish,t);}
 static double pulse(double a,double b,double c,double d,double t){return CinematicArt.pulse(a,b,c,d,t);}
 static V turn(double a,double r,double y){return polar(a,r,y);}

 // The comet enters quickly with a curved flight, accelerates into contact and becomes luminous vapor.
 static V corePosition(double t,double r,double room){
  double u=unit((t-.10)/1.77),x=Math.pow(u,1.52);
  double h=Math.max(.56,Math.min(3.35,room-.36));
  return bezier(v(-1.12*r,h,.53*r),v(-2.04*r,h*.91,-.90*r),
                v(-.14*r,1.20,-.61*r),v(0,.27,0),x);
 }
 static double coreRadius(double t){return (.145+.205*grow(.10,1.72,t))*grow(.01,.25,t)*end(1.87,2.52,t);}
 /** Closed luminous sphere with face lighting and spatial surface currents. The inner
  * material is never separated into chunks or opaque mechanical panels. */
 static void cometBall(Mesh m,V c,double radius,double elong,V dir,int n,double t,double opacity){
  if(radius<.001||opacity<.005)return;
  V a=dir.norm(),b=a.cross(v(0,0,1)).norm(),z=a.cross(b).norm();
  int rings=n,sides=n*2;
  for(int i=0;i<rings;i++)for(int j=0;j<sides;j++){
   V[] p=new V[4];int[] col=new int[4];
   int[] rr={i,i,i+1,i+1},jj={j,j+1,j+1,j};
   for(int k=0;k<4;k++){
    double phi=Math.PI*rr[k]/rings,th=TAU*jj[k]/sides;
    V nrm=a.mul(Math.cos(phi)).add(b.mul(Math.sin(phi)*Math.cos(th))).add(z.mul(Math.sin(phi)*Math.sin(th)));
    double f=.5+.5*Math.sin(th*3+phi*5-t*5)*Math.sin(phi);
    double front=.5+.5*nrm.dot(v(-.28,.6,.75).norm());
    p[k]=c.add(a.mul(Math.cos(phi)*radius*elong)).add(b.mul(Math.sin(phi)*Math.cos(th)*radius)).add(z.mul(Math.sin(phi)*Math.sin(th)*radius));
    int low=mix(0x388bff,0xacefff,.50*f+.29*front);
    col[k]=color(mix(low,0xfff6db,.42+.57*smooth(.16,.89,front)),opacity);
   }
   m.quadColors(p[0],p[1],p[2],p[3],new float[]{0,0,1,0,1,1,0,1},col);
  }
 }
 /** A coherent wake is sampled behind the head; individual sparks have their own age and inertia.
  * Each ring gets a decreasing radius and local frame, not a single rectangular ribbon. */
 static void wake(Mesh m,List<V> path,double radius,double opacity,int rgb,int sides){
  if(path.size()<2||radius<.001||opacity<.005)return;
  if(m.compact){path=ArrivalArt.reducePath(path,7);sides=Math.min(4,sides);}
  int n=path.size();var rings=new V[n][sides];V prev=null;
  for(int i=0;i<n;i++){
   double u=i/(double)(n-1);
   V tangent=path.get(Math.min(n-1,i+1)).sub(path.get(Math.max(0,i-1))).norm();
   V nrm=prev==null?v(0,0,1):prev;nrm=nrm.sub(tangent.mul(tangent.dot(nrm))).norm();
   if(Math.abs(nrm.dot(tangent))>.1)nrm=tangent.cross(v(1,0,0)).norm();
   V bin=tangent.cross(nrm).norm();prev=nrm;
   double rad=radius*Math.pow(1-u,1.23)*(.68+.32*Math.sin((u*.9+.1)*Math.PI));
   for(int j=0;j<sides;j++)rings[i][j]=path.get(i).add(nrm.mul(Math.cos(j*TAU/sides)*rad)).add(bin.mul(Math.sin(j*TAU/sides)*rad));
  }
  for(int i=0;i<n-1;i++){
   double u=i/(double)(n-1),v=(i+1d)/(n-1);
   int c0=color(mix(rgb,0xe9faff,.38*(1-u)),opacity*Math.pow(1-u,.82));
   int c1=color(mix(rgb,0xe9faff,.38*(1-v)),opacity*Math.pow(1-v,.82));
   for(int j=0;j<sides;j++){int k=(j+1)%sides;m.quadColors(rings[i][j],rings[i][k],rings[i+1][k],rings[i+1][j],new float[]{0,0,1,0,1,1,0,1},new int[]{c0,c0,c1,c1});}
  }
 }
 // Use the same travelling interface for skin and equipment. A flower opens at
 // its apex, whereas the comet impact sends its materialisation wave upwards.
 static double frontY(double y,boolean fromApex){return fromApex?2.1-y:y;}
 static void skinFront(Timeline.Layer l,List<Surface> all,double progress,int rimColor,double opacity,boolean fromApex){
  if(progress<=0)return;
  double height=ArrivalArt.revealHeight(progress);
  double ghost=!fromApex&&progress<1?.16*smooth(.02,.24,progress)*end(.64,1,progress):0;
  for(var f:all){
   V[] p=f.vertices();float[] uv=f.uv();
   double min=Arrays.stream(p).mapToDouble(v->frontY(v.y(),fromApex)).min().orElse(0),max=Arrays.stream(p).mapToDouble(v->frontY(v.y(),fromApex)).max().orElse(0);
   if(progress>=1||height>=max+.35)skin(l.b,f,opacity,0xffffff,ZERO,0);
   else if(height<=min-.35){
    if(ghost>.002)skin(l.b,f,ghost*opacity,0xffffff,ZERO,0);
    if(f.mask()==0&&ghost>.002)colored(l.light,f,rimColor,ghost*.25,normal(f).mul(.004));
   }else {
    // Split each quad: a soft local progression stays smooth even over a large torso panel.
    int rows=l.g.compact?1:5,cols=l.g.compact?1:4;
    for(int row=0;row<rows;row++)for(int col=0;col<cols;col++){
     double u0=(double)row/rows,u1=(row+1d)/rows,w0=(double)col/cols,w1=(col+1d)/cols;
     double[] u={u0,u1,u1,u0},w={w0,w0,w1,w1};V[] q=new V[4];float[] st=new float[8];int[] tint=new int[4],edge=new int[4];V normal=normal(f).mul(.006);
     for(int i=0;i<4;i++){
      q[i]=p[0].lerp(p[1],u[i]).lerp(p[3].lerp(p[2],u[i]),w[i]);
      st[i*2]=(float)((uv[0]*(1-u[i])+uv[2]*u[i])*(1-w[i])+(uv[6]*(1-u[i])+uv[4]*u[i])*w[i]);
      st[2*i+1]=(float)((uv[1]*(1-u[i])+uv[3]*u[i])*(1-w[i])+(uv[7]*(1-u[i])+uv[5]*u[i])*w[i]);
      double ht=frontY(q[i].y(),fromApex),near=smooth(ht-.22,ht+.23,height);
      tint[i]=color(0xffffff,opacity*(ghost+(1-ghost)*near));
      double band=Math.exp(-Math.pow((ht-height)/.16,2))*pulse(0,.12,.89,1,progress);
      edge[i]=color(rimColor,.48*band);
     }
     l.b.quadColors(q[0],q[1],q[2],q[3],st,tint);
     if(f.mask()==0)l.light.quadColors(q[0].add(normal),q[1].add(normal),q[2].add(normal),q[3].add(normal),new float[]{0,0,1,0,1,1,0,1},edge);
    }
   }
  }
 }
 static Timeline.Frame star(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  var l=new Timeline.Layer(q);l.pose=pose("join.falling_star",t,room,q.hands());var all=surfaces(skin,parts,l.pose);
  double r=Math.max(.78,scale(room)),fade=end(6.2,7,t);
  V center=corePosition(t,r,room),direction=center.sub(corePosition(Math.max(.10,t-.018),r,room)).norm();
  double radius=coreRadius(t),flightVis=grow(.06,.32,t)*end(1.87,2.56,t);
  if(radius>.001){
   double stretch=1+.075*grow(.50,1.7,t)*end(1.75,2.14,t);
   // Impact gently flattens the plasma and leaves a smaller hot seed. The head never looks like a ball of ice.

   l.halo.halo(center,radius*2.7,color(0x71bcff,flightVis*.72));
   // Crossed spark quads leave a hard diamond inside a spherical source in daylight.
   l.halo.halo(center,radius*5.03,color(0x78b5ff,flightVis*.38));
   l.halo.halo(center,radius*2.72,color(0xfff6d2,flightVis*.62));
   var path=new ArrayList<V>();int steps=q.count(16,25,36);
   for(int k=0;k<=steps;k++){
    double u=k/(double)steps,age=Math.max(.10,t-u*(.76+.25*grow(.8,1.7,t)));
    path.add(corePosition(age,r,room).sub(direction.mul(radius*.84*Math.pow(1-u,3))).add(v(.065*Math.sin(u*11-t*4)*u*u*r,.012+.19*u*u,.095*Math.sin(u*7-t*3)*u*r)));
   }
   if(t>.16){
    // A translucent full-size base wrote depth through all three emissive layers.
    // Put the chromatic contrast only along thin, lifted edges of the plasma.
    if(!q.crowd())for(int j=0;j<3;j++){
     var trails=new ArrayList<V>();
     V side=direction.cross(v(0,0,1)).norm(),normal=direction.cross(side).norm();
     for(int k=0;k<path.size();k++){
      double u=k/(double)(path.size()-1);
      double angle=j*TAU/3+.65*Math.sin(u*4.6-t*2.7)+u*2.2;
      double reach=radius*(.57+.87*Math.sin(Math.PI*u))*(1-u);
      V off=side.mul(Math.cos(angle)).add(normal.mul(Math.sin(angle)));
      trails.add(path.get(k).add(off.mul(reach)));
     }
     wake(l.g,trails,radius*.087,flightVis*.82,j==0?0x3262c9:0x435ac6,5);
     wake(l.light,trails,radius*.10,flightVis*.54,0x54caff,5);
    }
    wake(l.light,path,radius*1.21,flightVis*.78,0x4263f4,10);
    wake(l.light,path,radius*.79,flightVis*.77,0x86ebff,8);
    wake(l.light,path,radius*.46,flightVis*.90,0xe1f8ff,7);
    for(int j=0;j<2;j++){
     var edge=new ArrayList<V>();for(int k=0;k<path.size();k++){double u=k/(double)(path.size()-1),a=t*3+u*5+j*Math.PI;edge.add(path.get(k).add(v(Math.cos(a),0,Math.sin(a)).mul(radius*.72*(1-u))));}
     ribbon(l.light,edge,.021*flightVis,.009*flightVis,.14,color(j==0?0xcff8ff:0x9ca5fc,flightVis*.75));
    }
   }
   // Submit the photosphere last so the translucent wake cannot cut a wedge into its face.
   cometBall(l.light,center,radius,stretch,direction,q.count(8,12,16),t,flightVis);
  }
  // Individually released embers keep moving after impact, preserving the trajectory of the meteor.
  for(int j=0;j<q.count(16,30,48);j++){
   double birth=.28+1.50*rand(seed,j,1),age=t-birth,life=.46+.64*rand(seed,j,4);
   double vis=pulse(birth,birth+.065,birth+life*.52,birth+life,t);
   if(vis<.005)continue;
   V base=corePosition(birth,r,room),a=polar(rand(seed,j,5)*TAU,(.17+.37*rand(seed,j,6))*r,0);
   V p=base.add(a.mul(.35+age)).add(v(0,-age*.12-age*age*.25,0));
   l.light.authored("star",p,v(.017,.041,.017).mul(vis),v(t,j,.40),color(j%4==0?0xffe6aa:0x94d9ff,vis)); if(j%4==0)l.flare(p,.025*vis,0xe9f9ff,vis*.55);
  }
  // A low spreading shock wave transfers the energy into the ground, followed by a rising fountain.
  for(int j=0;j<3;j++){
   double delay=j*.15,age=Math.max(0,t-1.87-delay),u=1-Math.exp(-age*2.7),vis=pulse(1.87+delay,2.02+delay,2.45+delay,3.55+delay,t);
   CinematicArt.ring(l,v(0,.043+j*.023,0),(.09+u*(1.05+j*.20))*r,.021*vis*(1-j*.2),0,0,0x86d8ff,vis*.9,42);
  }
  // A hot seed rises from the shock, drawing wisps from the still-moving wake.
  double ignition=pulse(1.82,2.14,3.46,4.64,t),ascend=grow(2.04,4.54,t);
  if(ignition>.002){
   V heart=v(.085*Math.sin(ascend*TAU),.19+1.37*ascend,-.06*Math.sin(ascend*Math.PI));
   cometBall(l.light,heart,.165*ignition,1,v(0,1,0),q.count(5,7,9),t,ignition);
   l.halo.halo(heart,1.12*ignition,color(0xbef2ff,ignition*.72));
   for(int j=0;j<q.count(3,5,7);j++){
    double az=j*2.4+.84*t,bend=.46+.53*rand(seed,j,91);
    V from=polar(az,.66*r*ignition,.06);
    V knee=polar(az+.64,bend*r,.26+ascend*.57);
    var flow=new ArrayList<V>();
    for(int k=0;k<=15;k++){
     double f=k/15d;
     flow.add(bezier(heart,heart.add(polar(az+1.6,.24*r,.26)),knee,from,f));
    }
    wake(l.light,flow,.052*ignition,ignition*.82,j%2==0?0x87e8ff:0x9d9aff,6);
   }
  }
  double molten=pulse(1.87,2.14,2.64,4.23,t);
  if(molten>.005){
   ArrivalArt.pool(l.g,v(0,.018,0),(.18+.64*grow(1.87,2.42,t))*r*end(3.85,4.9,t),.055*molten,t*.7,32,color(0x579ac5,molten*.42));
   l.flare(v(0,.075,0),.44*molten,0x91deff,molten*.58);
   for(int j=0;j<3;j++){
    double spin=j*TAU/3+t*.91;
    var arc=new ArrayList<V>();
    for(int k=0;k<=14;k++){
     double f=k/14d;
     arc.add(polar(spin-1.42*f,(.19+.55*f)*r*molten,.10+.11*molten*(1-f)));
    }
    wake(l.light,arc,.032*molten,molten*.84,j==1?0xffe5aa:0x8dcfff,5);
   }
  }
  for(int j=0;j<q.count(14,24,36);j++){
   double delay=rand(seed,j,2)*.28,birth=1.87+delay,age=Math.max(0,t-birth),life=.65+.70*rand(seed,j,4);
   double a=rand(seed,j,1)*TAU,vel=.48+1.15*rand(seed,j,3),vy=.84+1.48*rand(seed,j,5);
   double vis=pulse(birth,birth+.08,birth+life*.48,birth+life,t);if(vis>.005){
    V at=polar(a,.13+vel*age*r,Math.max(.035,.075+vy*age-1.6*age*age));
    V prev=polar(a,.13+vel*Math.max(0,age-.095)*r,Math.max(.035,.075+vy*Math.max(0,age-.095)-1.6*Math.pow(Math.max(0,age-.095),2)));
    l.light.line(prev,at,.007*vis,color(0x9ce8ff,vis*.82));CinematicArt.mote(l,at,.026*vis,0xe1f6ff,vis);
   }
  }
  double reveal=materialization("join.falling_star",t);
  // A body-shaped, quiet constellation takes form above the landing point. Each point moves
  // toward its exact skin coordinate instead of a permanent separate sphere or shell.
  var faces=base(all);
  int stars=q.count(38,76,116);
  for(int j=0;j<stars;j++){
   var f=faces.get(Math.min(faces.size()-1,(int)(rand(seed,j,18)*faces.size())));
   double u=.13+.74*rand(seed,j,19),w=.12+.76*rand(seed,j,20);
   V dest=f.vertices()[0].lerp(f.vertices()[1],u).lerp(f.vertices()[3].lerp(f.vertices()[2],u),w);
   double y=unit(dest.y()/2.15),start=2.07+.44*y+.28*rand(seed,j,21),finish=3.24+1.31*y+.23*rand(seed,j,22);
   double travel=grow(start,finish,t),vis=pulse(start,start+.25,finish+.04,finish+.48,t);
   if(vis<.004)continue;
   double a=rand(seed,j,23)*TAU+travel*1.3,rr=(.25+.68*rand(seed,j,24))*r*(1-travel);
   V from=polar(a,rr,.07+.22*Math.sin(Math.PI*travel));
   V at=from.lerp(dest.add(normal(f).mul(.019)),travel).add(v(0,.20*Math.sin(Math.PI*travel),0));
   double sz=(.017+.026*rand(seed,j,25))*vis;
   if(j%3==0)l.g.sphere(at,sz*1.17,3,5,color(0x5c66c7,vis*.72));
   l.light.sphere(at,sz,5,7,color(j%5==0?0xffe6ca:0xb4e5ff,vis));
   if(j%5==0&&travel>.02){l.light.line(at,at.lerp(from,.09),.005*vis,color(0x79cfff,vis*.68));l.flare(at,.021*vis,0xe3f6ff,vis*.47);}
  }
  skinFront(l,all,reveal,0xd1f1ff,1,false);
  // Two weighted curves accompany the body reveal, spaced far enough apart to show the skin.
  for(int j=0;j<3;j++){
   double delay=j*.20,progress=grow(2.27+delay,5.25+delay,t),vis=pulse(2.27+delay,2.95+delay,4.85+delay,6.35+delay,t);
   var p=new ArrayList<V>();
   double escape=grow(4.5+delay,6.45+delay*.35,t),lead=.19+1.66*progress+.46*escape,len=(.60+.48*Math.sin(Math.PI*progress))*(1-.53*escape);
   for(int k=0;k<=36;k++){
    double u=k/36d,y=Math.max(.055,lead-len*(1-u)),a=j*TAU/3+(progress*2.1+u*.88)*TAU;
    double rr=(.39+.46*Math.sin(Math.PI*u)+.81*escape)*r;
    p.add(polar(a,rr,y));
   }
   ribbon(l.light,p,(j==0?.019:.010)*vis,.005*vis,.12,color(j==0?0xe0f3ff:0x9dc8ff,vis));
  }
  for(int j=0;j<q.count(10,18,26);j++){
   double u=rand(seed,j,1),a=rand(seed,j,2)*TAU,fly=grow(4.45+u*.35,6.85,t),vis=pulse(4.1+u*.3,4.85+u*.2,5.8+u*.3,6.97,t);
   V at=polar(a+fly*1.7,(.45+.90*fly)*r,.3+u*1.7+.13*Math.sin(fly*TAU+j));
   CinematicArt.mote(l,at,(.010+.018*u)*vis,0xbde9ff,vis*.9);
  }
  return l.result("cosmic",phase(t,1.87,2.64,4.72,6.1));
 }

 // A blossom starts as a real plant, the apex opens only when the bud is large enough
 // for the original unscaled player. The basal receptacle is the same through all phases.
 record PetalFlight(V pos,double yaw,double pitch,double roll,double scale,double visible){}
 static PetalFlight petalMotion(long seed,int j,double angle,double radius,double y,double t,double room){
  double start=5.02+.078*(j%6),finish=7.15+.048*(j%6);
  double u=unit((t-start)/(finish-start)),lift=smooth(start,start+.82,t);
  // One smooth, gradually accelerating revolution spread over two seconds (not a fast spin in place).
  double rev=u*u*(2-u),spin=TAU*rev;
  double finalR=radius+.92*room,rad=radius+(finalR-radius)*lift+.075*room*Math.sin(u*Math.PI);
  double h=(j<6?.23:.39)+.46*rand(seed,j,4);
  // Keep the foreground clear of the face. The rear whorl catches the higher gust.
  double high=.25*(1-Math.cos(TAU*u))*lift*(.5-.5*Math.sin(angle+spin));
  double wave=.13*Math.sin(u*TAU+j)*lift-.24*Math.sin(Math.PI*u)*lift*Math.max(0,Math.sin(angle+spin));
  V p=polar(angle+spin,rad,y+h*lift+wave+high);
  double dt=Math.max(0,t-finish),sign=rand(seed,j,11)<.5?-1:1,heading=angle+Math.PI/2+sign*(.39+.65*rand(seed,j,12));
  if(dt>0){
   V atEnd=polar(angle+TAU,finalR,y+h+.13*Math.sin(TAU+j));
   double v0=TAU*finalR/(finish-start),drag=(1-Math.exp(-dt*1.65))/1.65;
   V velocity=polar(angle+Math.PI/2,v0*drag,0).add(polar(heading,(.35+.38*rand(seed,j,13))*dt*dt*room,.12*dt));
   p=atEnd.add(velocity).add(v(0,.30*dt-.31*dt*dt+.075*Math.sin(dt*8+j)*dt,0));
  }
  double flutter=Math.sin(t*4.1+j*1.23)*lift,tilt=(rand(seed,j,17)-.5)*.49;
  // Their geometry stays unchanged during the first lift; loose petals then flex and taper as magic disperses.
  double scale=1-.43*smooth(.03,.61,u)-.14*smooth(.61,1,u);
  double exit=end(8.15+.045*(j%7),8.96,t);
  return new PetalFlight(p,angle+spin+dt*.65,(-.13+tilt)*lift+flutter*.21+dt*.14,flutter*.35+dt*sign*.42,scale*(.90+.10*exit),exit);
 }
 /** Petals have true thickness, an oval scalloped edge, cupped surface and a softly raised midrib.
  * A curved centreline rotates from a closed cup toward the open corolla while the root stays attached. */
 static void flowerPetal(Mesh m,Mesh veins,V anchor,double yaw,double len,double width,double open,double pitch,double roll,int rgb,double opacity,int detail){
  if(len<.006||width<.004||opacity<.004)return;
  int rows=m.compact?Math.min(4,detail):detail,cols=m.compact?2:6;var a=new V[rows+1][cols+1];var b=new V[rows+1][cols+1];double angle=-yaw;
  for(int i=0;i<=rows;i++){
   double u=i/(double)rows,shape=Math.pow(Math.sin(Math.PI*u),.69),s=width*(.024+.976*shape)*(1+.045*Math.sin(u*TAU*2+yaw));
   // Closed bud is pear-shaped: wide around shoulders, petals converge into the apex.
   double closeR=len*(.032+.295*shape-.091*Math.pow(u,4));double closeY=len*(u+.045*shape*Math.cos(yaw*2));
   // Open curve has an upturned tip, broad center and soft reflex instead of a 90 degree plane.
   double openR=len*(.04+u*.76+.15*Math.sin(Math.PI*u)),openY=len*(.16*Math.sin(Math.PI*u)+.16*u+.17*Math.pow(u,5));
   double radial=closeR+(openR-closeR)*open,y=closeY+(openY-closeY)*open;
   for(int j=0;j<=cols;j++){
    double w=j/(double)cols*2-1;
    double cup=len*.105*shape*w*w*(.72+.28*open),ruffle=len*.019*Math.sin(u*TAU*1.5+yaw*2.3)*Math.pow(Math.abs(w),2.5)*shape;
    V p=v(radial-cup,y+ruffle+.045*len*w*shape,s*w).rotX(roll).rotZ(pitch).rotY(angle).add(anchor);
    a[i][j]=p;
   }
  }
  // Offset along the local face normal. The old radial offset became tangent
  // to a horizontal petal at full bloom, causing alternating depth stripes.
  for(int i=0;i<=rows;i++)for(int j=0;j<=cols;j++){
   V du=a[Math.min(rows,i+1)][j].sub(a[Math.max(0,i-1)][j]);
   V dv=a[i][Math.min(cols,j+1)].sub(a[i][Math.max(0,j-1)]);
   double u=i/(double)rows;
   double thickness=Math.max(.001,len*.012*(.20+.80*Math.sin(Math.PI*u)));
   b[i][j]=a[i][j].sub(du.cross(dv).norm().mul(thickness));
  }
  for(int i=0;i<rows;i++)for(int j=0;j<cols;j++){
   double u=(i+.5)/rows,w=(j+.5)/cols,mid=1-Math.abs(w*2-1);
   int outer=mix(mix(rgb,0x8c315e,.36*(1-u)),0xffb7cf,.18+.48*u+.12*mid);
   int inner=mix(rgb,0xfff2d5,.16+.49*u+.12*mid);
   if((rgb>>8&255)>(rgb>>16&255)){
    outer=mix(rgb,0xa7d777,.14+.44*u);
    inner=mix(rgb,0xdcf8a5,.24+.37*mid);
   }
   m.quad(a[i][j],a[i+1][j],a[i+1][j+1],a[i][j+1],color(outer,opacity));
   m.quad(b[i][j+1],b[i+1][j+1],b[i+1][j],b[i][j],color(inner,opacity));
  }
  for(int i=0;i<rows;i++){ArrivalArt.face(m,a[i][0],b[i][0],b[i+1][0],a[i+1][0],color(rgb,opacity));ArrivalArt.face(m,a[i+1][cols],b[i+1][cols],b[i][cols],a[i][cols],color(rgb,opacity));}
  for(int j=0;j<cols;j++){ArrivalArt.face(m,a[0][j],a[0][j+1],b[0][j+1],b[0][j],color(rgb,opacity));ArrivalArt.face(m,a[rows][j+1],a[rows][j],b[rows][j],b[rows][j+1],color(rgb,opacity));}
  if(!m.compact&&detail>=9){
   for(int edge:new int[]{0,cols}){
    var rim=new ArrayList<V>();
    for(int i=1;i<=rows;i++)rim.add(a[i][edge]);
    ribbon(veins,rim,.008*Math.min(len,1),.003,0,color(mix(rgb,0xffeed9,.69),opacity*.88));
   }
  }
  // Fine embossed veins follow the inner and outer curved surface, not floating across concavity.
  V offset=v(.004,0,0).rotX(roll).rotZ(pitch).rotY(angle);
  var vein=new ArrayList<V>();for(int i=1;i<rows;i++)vein.add(b[i][cols/2].sub(offset));
  ribbon(veins,vein,.0055*Math.min(len,1),.0014,0,color(mix(rgb,0xffeed9,.55),opacity*.73));
  if(!m.compact&&detail>=12)for(int i=3;i<rows-3;i+=4)for(int side:new int[]{-1,1}){
   var v=List.of(b[i][3].sub(offset),b[i+1][3+side].sub(offset),b[i+2][3+2*side].sub(offset),b[i+3][3+3*side].sub(offset));
   ribbon(veins,v,.0029*Math.min(len,1),.0011,0,color(mix(rgb,0xffe8cb,.48),opacity*.57));
  }
 }
 static Timeline.Frame blossom(double t,long seed,Timeline.Detail q,float room,PlayerSkin skin,int parts){
  var l=new Timeline.Layer(q);l.pose=pose("join.blossom",t,room,q.hands());var all=surfaces(skin,parts,l.pose);
  double r=scale(room),fade=end(8.45,9,t),g=grow(.14,1.58,t),bud=grow(1.04,3.48,t),open=grow(3.26,5.31,t);
  double rootAlive=end(6.65,7.77,t),stemH=(.025+.32*g+.24*bud)*rootAlive;
  // The stalk is fully grown while the bud enlarges, then flexes under its weight. Flower never floats or pops into place.
  stemH*=1-.91*grow(1.9,3.45,t);
  V tip=v(.06*r*Math.sin(t*.7)*g,stemH,.035*r*Math.sin(t*.95)*g);
  double seedVis=pulse(.02,.24,.68,1.28,t);
  l.g.authored("tear",v(0,.07,0),v(.075,.054,.075).mul(seedVis),v(0,.7,1.1),color(0xbc935d,seedVis));
  var stem=new ArrayList<V>();
  for(int k=0;k<=24;k++){double u=k/24d;stem.add(bezier(v(0,.03,0),v(-.036,stemH*.32,0),v(.055,stemH*.66,.02),tip,u));}
  ArrivalArt.tendril(l.g,l.light,stem,.063*g*rootAlive,0,9,color(0x4c8051,rootAlive),0);
  for(int j=0;j<q.count(4,6,8);j++){
   double a=j*TAU/8+.12,reach=grow(.11+j*.055,1.40+j*.055,t),withdraw=end(6.30+j*.03,7.86,t);
   var p=new ArrayList<V>();for(int k=0;k<=20;k++){double u=k/20d*reach;p.add(polar(a+.28*Math.sin(u*4+j),(.035+.56*u)*r*withdraw,.023+.035*Math.sin(u*Math.PI)));}ArrivalArt.tendril(l.g,l.light,p,.027*reach*withdraw,j*.36,7,color(0x476c45,rootAlive),0);
  }
  // Four asymmetrical actual green leaves unfurl from the stalk and form the calyx, not loose decorations.
  for(int j=0;j<5;j++){
   double a=j*TAU/5+.33,leaf=grow(.50+j*.12,1.95+j*.12,t),release=end(6.44+j*.08,7.69+j*.04,t);
   V base=CinematicArt.along(stem,.23+.14*(j%3));double curl=.65+.14*Math.sin(t*1.3+j)*open;
   flowerPetal(l.g,l.g,base,a,(.35+.30*bud)*leaf*release,.17*leaf*release,curl,-.22,.13*leaf*Math.sin(t*1.2+j),0x579352,rootAlive,10);
  }
  double baseR=.11+.105*bud,capH=Math.min(2.42,Math.max(1.88,room-.10));
  // Six pointed sepals hug the base of the growing bud. The calyx itself opens with it
  // and sinks back after the petals leave; no boots project below the closed flower.
  for(int j=0;j<6;j++){
   double a=j*TAU/6+.19,emerge=grow(.96+j*.048,2.38+j*.048,t),shed=end(6.52+j*.04,7.86,t);
   V base=tip.add(polar(a,(.045+.18*bud)*Math.max(.92,r),-.025*bud));
   flowerPetal(l.g,l.g,base,a,(.24+.66*bud)*emerge*shed,.34*emerge*shed,.24+.70*open,-.09,.06*Math.sin(t*1.7+j),0x6a9554,rootAlive,q.count(8,10,12));
  }
  double length=(.085+(capH-.085)*bud); // comparable to player height, including head
  double spread=(.046+.58*bud)*Math.max(.94,r);int count=11;
  // A full closed bud hides the actor; it opens from outer row inward. All petals have stable positions and dimensions.
  for(int j=0;j<count;j++){
   boolean inner=j>=6;int index=inner?j-6:j,n=inner?5:6;
   double angle=index*TAU/n+(inner?.52:.16),delay=(inner?.32:0)+.035*index;
   double appear=grow(1.04+delay*.35,2.2+delay*.35,t),unfold=grow(3.24+delay,5.02+delay,t);
   double hinge=(inner?.10:.02)*Math.sin(Math.PI*unfold)+.035*Math.sin(t*1.6+j*.4)*unfold*end(5.42,5.9,t);
   double width=spread*(inner?.77:1)*appear*(.93+.14*rand(seed,j,33)),len=length*(inner?.92:1.04)*appear*(.94+.10*rand(seed,j,34));
   double releaseStart=5.02+.078*(j%6),lift=grow(releaseStart,releaseStart+.82,t);
   PetalFlight flight=petalMotion(seed,j,angle,baseR*(inner?.82:1)*r,tip.y(),t,r);
   V anchor=flight.pos().add(v(tip.x(),0,tip.z()));
   double yaw=flight.yaw();
   double pitch=flight.pitch(),roll=flight.roll();
   double folding=unfold*(1-.045*lift)+hinge*(1-lift)+.055*lift*Math.sin(t*4.6+j*1.2);
   int tint=inner?mix(0xffbfaa,0xffdfa1,rand(seed,j,35)*.28):mix(0xcc587e,0xe994a7,rand(seed,j,35)*.29);
   flowerPetal(l.g,l.light,anchor,yaw,len*flight.scale(),width*flight.scale(),Math.clamp(folding,0,1.08),pitch,roll,tint,appear*flight.visible(),q.count(9,12,16));
  }
  // Short, curved stamens are revealed only as the cup opens; no second miniature flower.
  for(int j=0;j<q.count(8,12,16);j++){
   double a=j*TAU/16,vis=grow(2.38+j*.035,3.75+j*.035,t)*end(5.85+j*.025,7.25,t);
   V low=tip.add(polar(a,.14*r,.025)),high=tip.add(polar(a,.35*r+.12*open,.30+.30*bud));
   var stemlet=List.of(low,low.lerp(high,.5).add(polar(a,.06,.02)),high);
   ArrivalArt.tendril(l.g,l.light,stemlet,.014*vis,0,6,color(0xe4cc81,vis),0);
   CinematicArt.mote(l,high,.029*vis,0xffe3a6,vis);
  }
  // The skin is formed before the petals have opened fully; a thin warm growing front
  // gives real progression, while the actor's dimensions remain native. No global scaling.
  double reveal=materialization("join.blossom",t);
  skinFront(l,all,reveal,0xffd9b8,1,true);
  for(int j=0;j<q.count(10,18,27);j++){
   double u=rand(seed,j,2),a=rand(seed,j,1)*TAU,birth=3.20+u*.8,age=grow(birth,8.52,t),vis=pulse(birth,birth+.25,7.10+u*.40,8.92,t);
   V at=polar(a+age*TAU*.86,(.14+.98*age)*r,.18+u*.48+1.32*Math.sin(age*Math.PI*.72)+.14*Math.sin(t*2+j));
   CinematicArt.mote(l,at,(.012+.012*u)*vis,j%3==0?0xd4eaa4:0xffe6b5,vis*.8);
  }
  return l.result("white",phase(t,1.55,3.24,5.34,6.18));
 }
}

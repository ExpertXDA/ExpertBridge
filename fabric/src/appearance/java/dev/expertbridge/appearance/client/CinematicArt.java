package dev.expertbridge.appearance.client;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.BodyMesh.*;
import dev.expertbridge.appearance.client.Geometry.V;
import dev.expertbridge.appearance.client.Geometry.Mesh;

/** Secondary animation and original closed meshes for the long-form arrivals. */
final class CinematicArt {
 static final double TAU=Math.PI*2;
 static V polar(double a,double r,double y){return v(r*Math.cos(a),y,r*Math.sin(a));}
 static double end(double a,double b,double t){return 1-smooth(a,b,t);}
 static double pulse(double a,double b,double c,double d,double t){return smooth(a,b,t)*end(c,d,t);}
 static V bezier(V a,V b,V c,V d,double t){double u=1-t;return a.mul(u*u*u).add(b.mul(3*u*u*t)).add(c.mul(3*u*t*t)).add(d.mul(t*t*t));}
 static V rotate(V p,V r){return p.rotX(r.x()).rotY(r.y()).rotZ(r.z());}
 static V along(List<V> path,double u){double x=Math.clamp(u,0,1)*(path.size()-1);int i=Math.min(path.size()-2,(int)x);return path.get(i).lerp(path.get(i+1),x-i);}
 /** White luminous core and a narrow satin sheath. A single primary stroke has hierarchy. */
 // At the end of the pullback a twisting strand can be thinner than
 // one pixel even at its centre. Round its cross-section as it leaves
 // the body and transfer the final taper to opacity in small previews.
 static void looseThread(Timeline.Layer l,List<V> p,double width,double strength,boolean accent,double pixels,double peel){
  if(pixels<=0||peel<=0){thread(l,p,width,strength,accent);return;}
  if(width<=0||strength<=0)return;
  double blend=smooth(.2,.94,peel)*(1-smooth(88,168,pixels));
  double radius=Math.min(.016,.69/pixels);
  double w=width+Math.max(0,radius-width)*blend;
  double depth=width*(accent?.22:.25);
  double h=depth+Math.max(0,radius*.86-depth)*blend;
  double opacity=strength*Math.pow(width/w,.62);
  ArrivalArt.ribbon(accent?l.light:l.g,p,w,h,.28,color(accent?0xfff0cc:0xc9bca9,opacity));
 }
 static void thread(Timeline.Layer l,List<V> p,double width,double strength,boolean accent){
  if(width<.0005||strength<.005||p.size()<2)return;
  if(accent)ArrivalArt.ribbon(l.light,p,width,width*.22,.28,color(0xfff0cc,strength));
  else ArrivalArt.ribbon(l.g,p,width,width*.25,.28,color(0xc9bca9,strength));
 }
 // Light returned from the tentacles catches the outside of each arm.
 // Resolve it in the posed shoulder frame so it also descends with the body.
 private static final float[] REFLECTION_UV={0,0,1,0,1,1,0,1};
 static double shoulderLight(V vertex,V pivot,double time){
  double side=Math.abs(vertex.x())-Math.abs(pivot.x());
  double outside=smooth(-.12,.14,side);
  double height=smooth(-.64,.08,vertex.y()-pivot.y());
  double glint=.86+.14*Math.cos((vertex.y()-pivot.y())*5+time*5+vertex.x()*2);
  return (.055+.24*outside+.11*height)*glint*smooth(2.84,3.36,time);
 }
 static void voidReflection(Mesh mesh,V[] points,V normal,int bone,BodyMesh.Pose pose,
                            double t,double base,double fade,boolean armor){
  V n=normal.mul(armor?.003:.002);
  int rgb=armor?0xa082ed:0xb08bfc;
  if(bone<2||bone>7||t<=2.84){
   mesh.quad(points[0].add(n),points[1].add(n),points[2].add(n),points[3].add(n),color(rgb,base*fade));
   return;
  }
  V pivot=pose.point(bone<5?2:5);
  int[] colors=new int[4];
  for(int j=0;j<4;j++)colors[j]=color(rgb,(base+shoulderLight(points[j],pivot,t))*fade);
  mesh.quadColors(points[0].add(n),points[1].add(n),points[2].add(n),points[3].add(n),REFLECTION_UV,colors);
 }
 static void mote(Timeline.Layer l,V at,double radius,int rgb,double a){
  if(radius<.002||a<.006)return;
  if(l.g.compact){l.g.spark(at,radius,color(rgb,a));return;}
  // Small actual solid grains; glow accents are subordinate to the geometry.
  l.g.authored("crystal_shard_0",at,v(radius*.73,radius*1.12,radius*.73),v(.2,at.x()*3,.45),color(rgb,a));
 }
 static void ring(Timeline.Layer l,V center,double radius,double width,double tilt,double yaw,int rgb,double a,int n){
  if(radius<.008||a<.005||width<.001)return;
  if(l.g.compact)n=Math.min(n,radius<.25?8:14);
  var path=new ArrayList<V>();for(int j=0;j<=n;j++){double x=j*TAU/n;path.add(polar(x,radius,0).rotZ(tilt).rotY(yaw).add(center));}
  double[] widths=new double[path.size()];Arrays.fill(widths,width);
  l.g.tube(path,widths,6,color(rgb,a*.8));if(width>.005){Arrays.fill(widths,width*.40);l.light.tube(path,widths,4,color(mix(rgb,0xffffff,.48),a*.82));}
 }
 /** Gravity follows the same liquid/skin boundary on body and armor. Its signed height
  * decreases monotonically at every point; waves add a small asymmetric edge, never inversion. */
 static double drainHeight(double amount){return 2.42-2.65*Math.clamp(amount,0,1);}
 static double drainField(V p,double progress){
  double wave=(.045*Math.sin(p.x()*20.3+p.z()*17.1)+.019*Math.cos(p.z()*28-p.x()*13))*Math.sin(Math.PI*Math.clamp(progress,0,1));
  return p.y()-drainHeight(progress)-wave;
 }
 static List<UVertex> drainClip(List<UVertex> in,double progress,boolean above){
  if(in.isEmpty())return in;
  var out=new ArrayList<UVertex>();UVertex previous=in.getLast();double a=drainField(previous.p(),progress);boolean before=above?a>=-1e-8:a<=1e-8;
  for(var next:in){double b=drainField(next.p(),progress);boolean after=above?b>=-1e-8:b<=1e-8;
   if(before!=after&&Math.abs(a-b)>1e-9)out.add(previous.lerp(next,Math.clamp(a/(a-b),0,1)));
   if(after)out.add(next);previous=next;a=b;before=after;
  }return out;
 }
 /** The emerging actor is clipped by the floor. When the darkness drains, exposed original
  * UVs are ABOVE the receding wet edge and the remaining physical dark coating is BELOW it. */
 static int inkReflection(int pigment,V normal){
  // Let the wet silhouette pick up skylight on shoulders and a cooler side reflection.
  double top=Math.max(0,normal.y()),side=Math.abs(normal.x());
  double key=Math.max(0,normal.dot(v(-.42,.78,.46).norm()));
  int base=shade(pigment,.78+.22*key);
  return mix(base,0x948dd8,.045+.17*side+.24*top);
 }
 static void emerges(Timeline.Layer l,List<Surface> all,double floor,double revealed,int rgb,boolean textured){
  for(var f:all){
   var p=BodyMesh.clip(polygon(f),1,floor,true);if(p.size()<3)continue;
   var restored=revealed<=0?List.<UVertex>of():revealed>=1?p:drainClip(p,revealed,true);
   if(restored.size()>=3)drawPoly(l.b,new Poly(restored),ZERO,ZERO,ZERO,1,0xffffff,1,0);
   if(f.mask()!=0||revealed>=1)continue;
   var dark=revealed<=0?p:drainClip(p,revealed,false);
   if(dark.size()<3)continue;
   V n=normal(f);
   int shaded=inkReflection(rgb,n);
   drawPoly(textured?l.p:l.g,new Poly(dark),ZERO,ZERO,ZERO,1,shaded,1,0);
  }
 }
 // Eased downward motion on the posed surface. Both ends are tapered so the
 // pulse can cross a joint without leaving a hard edge on the adjoining panel.
 static double runnel(double y,double time,double phase){
  double front=2.24-.92*(time-2.36-phase);
  double d=(y-front)/.48;
  return smooth(-.1,.04,d)*(1-smooth(.09,.98,d));
 }
 static void wetRim(Mesh light,Surface f,double t,double reveal,double floor){
  V normal=normal(f);
  if(Math.abs(normal.y())>.66)return;
  V[] p=f.vertices();
  // Elbow bands are often much shorter than a skin pixel. The longest
  // world-height delta can run across a raised wrist instead of down it.
  float[] uv=f.uv();
  int step=Math.abs(uv[1]-uv[3])>Math.abs(uv[1]-uv[7])?1:3;
  V a=p[0],b=p[4-step],c=p[step],d=p[2];
  if(a.y()+b.y()<c.y()+d.y()){V v=a;a=c;c=v;v=b;b=d;d=v;}
  double h=Math.min(a.y()-c.y(),b.y()-d.y());
  if(h<.002||Math.max(a.y(),b.y())<floor)return;
  int count=Math.clamp((int)Math.ceil(h*15),1,11);
  V off=normal.mul(.0035);
  for(int edge=0;edge<2;edge++){
   double phase=.21*edge+.20*normal.x()+.13*region(f.bone());
   V left=null,right=null;
   int last=0;
   for(int j=0;j<=count;j++){
    double u=j/(double)count;
    V first=a.lerp(c,u),second=b.lerp(d,u);
    double y=(first.y()+second.y())*.5;
    double wave=runnel(y,t,phase)+runnel(y,t,phase+1.23);
    double side=.084+.031*Math.sin(y*12+t*3.1+phase)+.038*wave;
    V center=first.lerp(second,edge==0?side:1-side);
    double fade=smooth(floor+.005,floor+.15,center.y())*(1-smooth(-.23,-.04,drainField(center,reveal)));
    double width=(.003+wave*.008)*fade;
    V half=second.sub(first).norm().mul(width);
    V l=center.add(off).sub(half),r=center.add(off).add(half);
    int col=color(0xaca8ed,fade*(.036+wave*.34)*smooth(2.44,3.35,t));
    if(j!=0)light.quadColors(left,right,r,l,REFLECTION_UV,new int[]{last,last,col,col});
    left=l;right=r;last=col;
   }
  }
 }
 // Interpolate on the real armor UV, preserving holes in the visor, sleeves
 // and leggings. Only the vertices below the drain edge carry this tint.
 static int wetArmorTint(V point,int pigment,double t,double reveal){
  double phase=.32+.27*point.x()+.14*Math.sin(6*point.z());
  double ripple=runnel(point.y(),t,phase)+runnel(point.y(),t,phase+1.23);
  double lip=smooth(-.23,-.01,drainField(point,reveal))*smooth(0,.1,reveal);
  return mix(pigment,0x9483d4,.28*ripple+.22*lip);
 }
 static void coatArmor(Mesh mesh,List<UVertex> polygon,V normal,double t,double reveal,boolean compact){
  int pigment=inkReflection(0x432749,normal);
  double opacity=smooth(1.12,1.52,t);
  if(compact){drawPoly(mesh,new Poly(polygon),ZERO,ZERO,ZERO,1,pigment,opacity,0);return;}
  int[] colors=new int[polygon.size()];
  for(int j=0;j<colors.length;j++)colors[j]=color(wetArmorTint(polygon.get(j).p(),pigment,t,reveal),opacity);
  var a=polygon.getFirst();
  for(int j=1;j+1<colors.length;j++){
   var b=polygon.get(j);var c=polygon.get(j+1);
   mesh.quadColors(a.p(),b.p(),c.p(),c.p(),new float[]{a.u(),a.v(),b.u(),b.v(),c.u(),c.v(),c.u(),c.v()},
     new int[]{colors[0],colors[j],colors[j+1],colors[j+1]});
  }
 }
 /** Analytic gravity-fed black rivulet: y is monotonically decreasing, only x/z drift. */
 static V inkFall(V at,V normal,double amount){
  double u=Math.clamp(amount,0,1),y=.045+(Math.max(.045,at.y())-.045)*(1-u*u);
  return v(at.x(),y,at.z()).add(v(normal.x(),0,normal.z()).mul(.018+.13*u*u));
 }
 private static V point(double a,double r,double z){return v(Math.cos(a)*r,Math.sin(a)*r,z);}
 /** Deliberately open three-dimensional brass gear, integral teeth and spokes. */
 static void gear(Timeline.Layer l,V center,double r,double depth,double a,double yaw,double rot,int teeth,int rgb){
  if(r<.012||a<.006)return;
  if(l.g.compact)teeth=(teeth+1)/2;
  int n=teeth*4;V[][] vr=new V[n][4];
  for(int j=0;j<n;j++){double q=j*TAU/n+rot,rr=r*((j%4==1||j%4==2)?1.10:1);
   V outer=point(q,rr,depth),inner=point(q,r*.65,depth),innerB=point(q,r*.65,-depth),outerB=point(q,rr,-depth);
   V[] v={outer,inner,innerB,outerB};for(int k=0;k<4;k++)vr[j][k]=v[k].rotY(yaw).add(center);}
  for(int j=0;j<n;j++){int k=(j+1)%n;for(int i=0;i<4;i++){int b=(i+1)%4;ArrivalArt.face(l.g,vr[j][i],vr[k][i],vr[k][b],vr[j][b],color(i==0?rgb:shade(color(rgb,1),.72),a));}}
  for(int j=0;j<4;j++){double q=j*TAU/4+rot;V at=point(q,r*.34,0).rotY(yaw).add(center);l.g.box(at,v(r*.36,r*.06,depth*.76),v(0,yaw,q),color(rgb,a));}
  l.g.box(center,v(r*.13,r*.13,depth*1.2),v(0,yaw,rot),color(mix(rgb,0xffdb94,.28),a));
 }
}

package dev.expertbridge.appearance.client;
import dev.expertbridge.client.ImprintSkinMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.entity.player.PlayerModelType;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import dev.expertbridge.appearance.client.Geometry.V;

final class BodyMesh {
 private static EntityModelSet owner;private static ImprintSkinMesh wide,slim;private static final Map<String,List<Volume>> volumeCache=new HashMap<>();
 static ImprintSkinMesh model(PlayerSkin skin){
  var set=Minecraft.getInstance().getEntityModels();
  if(set!=owner){wide=new ImprintSkinMesh(set,false);slim=new ImprintSkinMesh(set,true);owner=set;volumeCache.clear();}
  return skin.model()==PlayerModelType.SLIM?slim:wide;
 }
 /** One rigidly hierarchical canonical skin rig. The two limb split offsets match Bridge's baked UV mesh:
  * distal arm x is one pixel further out, elbow/wrist are 4 pixels apart, knee/ankle are 6/4.
  * All joints are absolute by forward kinematics; skinning never invents separate body positions. */
 record Joint(V pivot,org.joml.Quaternionf rotation){}
 static final class Pose{
  private final Joint[] joints=new Joint[14];
  private final double lift;
  Pose(double lift,double lean,double resist,double time){
   this.lift=lift;
   // Two distinct, damped resistance impulses; local rotations are always relative to the parent.
   double oscillation=resist*(.65*Math.sin((time-1.45)*10)+.25*Math.sin((time-1.45)*17));
   var pelvis=new Joint(v(0,.75+lift,0),q(lean,0,resist*.075*Math.sin(time*8)));
   joints[1]=pelvis;
   joints[0]=child(pelvis,v(0,.75,0),q(resist*.16*Math.sin(time*11)-.10*resist,0,-oscillation*.075));
   for(int side=0;side<2;side++){
    double sign=side==0?-1:1;int arm=2+side*3,leg=8+side*3;
    double phase=time*9+side*2.1;
    joints[arm]=child(pelvis,v(sign*5/16d,10/16d,0),q(resist*(.17+.28*Math.sin(phase)),0,sign*resist*(.19+.11*Math.cos(phase))));
    joints[arm+1]=child(joints[arm],v(sign/16d,-4/16d,0),q(-resist*(.40+.17*Math.cos(phase)),0,0));
    joints[arm+2]=child(joints[arm+1],v(0,-4/16d,0),q(resist*.08*Math.sin(time*10+side),0,0));
    joints[leg]=child(pelvis,v(sign*2/16d,0,0),q(resist*.20*Math.sin(time*8+side*2),0,sign*resist*.045));
    joints[leg+1]=child(joints[leg],v(0,-6/16d,0),q(resist*(.22+.1*Math.cos(time*8+side)),0,0));
    joints[leg+2]=child(joints[leg+1],v(0,-4/16d,0),q(-resist*.14,0,0));
   }
  }
  Pose(TrailPath.Stance s){
   lift=s.lift();
   var root=new Joint(v(0,.75+lift,0),q(s.lean(),s.yaw(),0));
   joints[1]=root;joints[0]=child(root,v(0,.75,0),q(s.pitch()-s.lean(),s.head()-s.yaw(),0));
   for(int i=0;i<2;i++){
    double sign=i==0?-1:1;int arm=2+3*i,leg=8+3*i;
    joints[arm]=child(root,v(sign*5/16d,10/16d,0),q(sign*s.swing(),0,sign*.045));
    joints[arm+1]=child(joints[arm],v(sign/16d,-.25,0),q(0,0,0));
    joints[arm+2]=child(joints[arm+1],v(0,-.25,0),q(0,0,0));
    joints[leg]=child(root,v(sign*.125,0,0),q(-sign*s.swing()*1.4,0,0));
    joints[leg+1]=child(joints[leg],v(0,-.375,0),q(0,0,0));
    joints[leg+2]=child(joints[leg+1],v(0,-.25,0),q(0,0,0));
   }
  }
  Pose(Choreography.Sample key){
   V root=key.get("root_position");lift=root.y();
   var pelvis=new Joint(root.add(v(0,.75,0)),degrees(key.get("root_rotation")));
   joints[1]=pelvis;joints[0]=child(pelvis,v(0,.75,0),degrees(key.get("head")));
   for(int side=0;side<2;side++){
    double sign=side==0?-1:1;String flank=side==0?"_r":"_l";int arm=2+side*3,leg=8+side*3;
    joints[arm]=child(pelvis,v(sign*5/16d,10/16d,0),degrees(key.get("upper_arm"+flank)));
    joints[arm+1]=child(joints[arm],v(sign/16d,-4/16d,0),degrees(key.get("forearm"+flank)));
    joints[arm+2]=child(joints[arm+1],v(0,-4/16d,0),degrees(key.get("hand"+flank)));
    joints[leg]=child(pelvis,v(sign*2/16d,0,0),degrees(key.get("thigh"+flank)));
    joints[leg+1]=child(joints[leg],v(0,-6/16d,0),degrees(key.get("shin"+flank)));
    joints[leg+2]=child(joints[leg+1],v(0,-4/16d,0),degrees(key.get("foot"+flank)));
   }
  }
  private static org.joml.Quaternionf degrees(V r){return q(Math.toRadians(r.x()),Math.toRadians(r.y()),Math.toRadians(r.z()));}
  private static org.joml.Quaternionf q(double x,double y,double z){return new org.joml.Quaternionf().rotationZYX((float)z,(float)y,(float)x);}
  private static Joint child(Joint parent,V offset,org.joml.Quaternionf local){return new Joint(parent.pivot().add(rotate(parent.rotation(),offset)),new org.joml.Quaternionf(parent.rotation()).mul(local).normalize());}
  static V rotate(org.joml.Quaternionf q,V point){var v=q.transform(new org.joml.Vector3f((float)point.x(),(float)point.y(),(float)point.z()));return Geometry.v(v.x,v.y,v.z);}
  V point(int j){return joints[j].pivot();}
  Joint joint(int j){return joints[j];}
  double lift(){return lift;}
  V transform(int j,V v){var bone=joints[j];return rotate(bone.rotation(),v).add(bone.pivot());}
  V vertex(ImprintSkinMesh.Vertex p){
   var a=transform(p.a(),v(p.ax(),p.ay(),p.az()));
   if(p.a()==p.b())return a;
   // The exported Bridge imprint has an intentional shoulder-to-torso weld for carry poses.
   // Cosmetic standing/death choreography instead needs the vanilla rigid upper-arm cube,
   // including its top face and outer sleeve. A torso target distorts that cube into a spike.
   if(p.b()==1&&(p.a()==2||p.a()==5))return a;
   return a.lerp(transform(p.b(),v(p.bx(),p.by(),p.bz())),p.weight());
  }
 }
 record Surface(V[] vertices,float[] uv,V center,int bone,int mask){}
 static List<Surface> surfaces(PlayerSkin skin,int parts,Pose pose){
  var out=new ArrayList<Surface>();
  for(var q:model(skin).quads()){
   if(q.mask()!=0&&(q.mask()&parts)==0)continue;
   var pts=new V[4];var uv=new float[8];V center=ZERO;
   for(int i=0;i<4;i++){var z=q.vertices()[i];pts[i]=pose.vertex(z);uv[i*2]=z.u();uv[i*2+1]=z.v();center=center.add(pts[i].mul(.25));}
   out.add(new Surface(pts,uv,center,q.vertices()[0].a(),q.mask()));
  }return out;
 }
 static void skin(Geometry.Mesh dst,Surface f,double opacity,int rgb,V displacement,float shift){
  if(opacity<=.002)return;
  var p=f.vertices();float[] uv=f.uv().clone();if(shift!=0)for(int j=0;j<uv.length;j+=2)uv[j]=Math.clamp(uv[j]+shift,0,.999f);
  dst.quad(p[0].add(displacement),p[1].add(displacement),p[2].add(displacement),p[3].add(displacement),uv,color(rgb,opacity));
 }
 static void colored(Geometry.Mesh dst,Surface f,int rgb,double alpha,V off){var p=f.vertices();dst.quad(p[0].add(off),p[1].add(off),p[2].add(off),p[3].add(off),color(rgb,alpha));}
 static void material(Geometry.Mesh dst,Surface f,int rgb,double alpha,double shift,V off){
  if(alpha<.002)return;var p=f.vertices();float[] uv=f.uv().clone();
  for(int i=0;i<uv.length;i+=2){uv[i]=(float)((uv[i]+shift)%1);if(uv[i]<0)uv[i]+=1;uv[i+1]=(float)((uv[i+1]+shift*.45)%1);}
  dst.quad(p[0].add(off),p[1].add(off),p[2].add(off),p[3].add(off),uv,color(rgb,alpha));
 }
 static V normal(Surface s){return s.vertices()[1].sub(s.vertices()[0]).cross(s.vertices()[2].sub(s.vertices()[0])).norm();}
 static Surface deform(Surface f,V center,V offset,double scale){
  V[] p=f.vertices().clone();for(int i=0;i<p.length;i++)p[i]=move(p[i],center,offset,ZERO,scale);
  return new Surface(p,f.uv(),move(f.center(),center,offset,ZERO,scale),f.bone(),f.mask());
 }
 static void masked(Geometry.Mesh skin,Geometry.Mesh pigment,Surface f,java.util.function.ToDoubleFunction<V> mask,double envelope,int materialRgb,double shift){
  if(envelope<=.001)return;
  V[] p=f.vertices();float[] uv=f.uv();int[] source=new int[4],target=new int[4];float[] materialUv=uv.clone();
  for(int i=0;i<4;i++){
   double amount=Math.clamp(mask.applyAsDouble(p[i]),0,1);
   source[i]=color(0xffffff,(1-smooth(.46,.995,amount))*envelope);
   target[i]=color(materialRgb,smooth(.01,.65,amount)*envelope);
   materialUv[i*2]=(float)(materialUv[i*2]+shift);
   materialUv[i*2+1]=(float)(materialUv[i*2+1]+shift*.5);
  }
  skin.quadColors(p[0],p[1],p[2],p[3],uv,source);
  // Material keeps the original base cuboid seams. The optional outer skin layer fades without turning transparent texels into solid geometry.
  if(f.mask()==0){V n=normal(f).mul(.0007);pigment.quadColors(p[0].add(n),p[1].add(n),p[2].add(n),p[3].add(n),materialUv,target);}
 }
 record UVertex(V p,float u,float v){
  UVertex lerp(UVertex b,double a){return new UVertex(p.lerp(b.p,a),(float)(u+(b.u-u)*a),(float)(v+(b.v-v)*a));}
 }
 record Poly(List<UVertex> vertices){}
 record Slice(Poly face,int band){}
 record Volume(V center,V half,List<Poly> skin,int region){}
 static List<UVertex> polygon(Surface s){
  var out=new ArrayList<UVertex>(4);
  for(int i=0;i<4;i++)out.add(new UVertex(s.vertices()[i],s.uv()[i*2],s.uv()[i*2+1]));
  return out;
 }
 private static double component(V p,int axis){return axis==0?p.x():axis==1?p.y():p.z();}
 static List<UVertex> clip(List<UVertex> points,int axis,double boundary,boolean greater){
  if(points.isEmpty())return points;
  var out=new ArrayList<UVertex>();var last=points.getLast();double a=component(last.p(),axis)-boundary;
  boolean before=greater?a>=-1e-7:a<=1e-7;
  for(var next:points){
   double b=component(next.p(),axis)-boundary;boolean after=greater?b>=-1e-7:b<=1e-7;
   if(before!=after&&Math.abs(a-b)>1e-8)out.add(last.lerp(next,Math.clamp(a/(a-b),0,1)));
   if(after)out.add(next);
   last=next;a=b;before=after;
  }
  return out;
 }
 static List<Slice> slices(List<Surface> surfaces,double h){
  var out=new ArrayList<Slice>();
  for(var surface:surfaces){
   if(surface.mask()!=0)continue;
   var p=polygon(surface);
   int min=(int)Math.floor(p.stream().mapToDouble(v->v.p().y()).min().orElse(0)/h),
       max=(int)Math.floor((p.stream().mapToDouble(v->v.p().y()).max().orElse(0)-1e-7)/h);
   for(int band=min;band<=Math.max(min,max);band++){
    var clipped=clip(clip(p,1,band*h,true),1,(band+1)*h,false);
    if(clipped.size()>=3)out.add(new Slice(new Poly(List.copyOf(clipped)),band));
   }
  }
  return out;
 }
 static void drawPoly(Geometry.Mesh target,Poly poly,V center,V offset,V rotation,double scale,int rgb,double alpha,float uvShift){
  var vertices=poly.vertices();if(vertices.size()<3||alpha<=.001)return;
  var a=vertices.getFirst();
  for(int j=1;j<vertices.size()-1;j++){
   var b=vertices.get(j);var c=vertices.get(j+1);
   var p=move(a.p(),center,offset,rotation,scale);
   var q=move(b.p(),center,offset,rotation,scale);
   var r=move(c.p(),center,offset,rotation,scale);
   target.quad(p,q,r,r,new float[]{a.u()+uvShift,a.v(),b.u()+uvShift,b.v(),c.u()+uvShift,c.v(),c.u()+uvShift,c.v()},color(rgb,alpha));
  }
 }
 static V move(V p,V center,V offset,V rotation,double scale){return p.sub(center).mul(scale).rotX(rotation.x()).rotY(rotation.y()).rotZ(rotation.z()).add(center).add(offset);}
 static int region(int bone){return bone<=1?bone:bone<=4?2:bone<=7?3:bone<=10?4:5;}
 static List<Volume> volumes(PlayerSkin skin,dev.expertbridge.appearance.common.Preferences.Quality quality){
  model(skin);
  String key=skin.model().name()+":"+quality;
  return volumeCache.computeIfAbsent(key,k->{
   var groups=new ArrayList<List<Surface>>();for(int i=0;i<6;i++)groups.add(new ArrayList<>());
   for(var s:surfaces(skin,0,new Pose(0,0,0,0)))if(s.mask()==0)groups.get(region(s.bone())).add(s);
   var result=new ArrayList<Volume>();
   for(int part=0;part<6;part++){
    var group=groups.get(part);if(group.isEmpty())continue;
    double x0=9,y0=9,z0=9,x1=-9,y1=-9,z1=-9;
    for(var s:group)for(var pt:s.vertices()){
     x0=Math.min(x0,pt.x());y0=Math.min(y0,pt.y());z0=Math.min(z0,pt.z());x1=Math.max(x1,pt.x());y1=Math.max(y1,pt.y());z1=Math.max(z1,pt.z());
    }
    int nx=quality.count(1,2,2),ny=part==0?quality.count(2,2,2):quality.count(3,3,3),nz=quality.count(1,1,2);
    double wx=(x1-x0)/nx,wy=(y1-y0)/ny,wz=(z1-z0)/nz;
    for(int ix=0;ix<nx;ix++)for(int iy=0;iy<ny;iy++)for(int iz=0;iz<nz;iz++){
     double ax=x0+ix*wx,ay=y0+iy*wy,az=z0+iz*wz;
     var polys=new ArrayList<Poly>();
     for(var s:group){
      var clipped=polygon(s);
      clipped=clip(clip(clipped,0,ax,true),0,ax+wx,false);
      clipped=clip(clip(clipped,1,ay,true),1,ay+wy,false);
      clipped=clip(clip(clipped,2,az,true),2,az+wz,false);
      if(clipped.size()>=3)polys.add(new Poly(List.copyOf(clipped)));
     }
     if(!polys.isEmpty())result.add(new Volume(v(ax+wx/2,ay+wy/2,az+wz/2),v(wx/2,wy/2,wz/2),List.copyOf(polys),part));
    }
   }
   return List.copyOf(result);
  });
 }
 static void volume(Geometry.Mesh skin,Geometry.Mesh interior,Volume chunk,V offset,V rotation,double scale,double alpha,int skinTint,int core,float uvShift){
  if(scale<.003||alpha<.003)return;
  // Closed, inset cuboid with the true clipped original texture on its exterior.
  interior.box(chunk.center().add(offset),chunk.half().mul(.985*scale),rotation,color(core,alpha));
  for(var polygon:chunk.skin())drawPoly(skin,polygon,chunk.center(),offset,rotation,scale,skinTint,alpha,uvShift);
 }
 static void extrude(Geometry.Mesh skin,Geometry.Mesh material,Surface f,V off,V rotation,double s,double alpha,int tint){
  if(s<=.005||alpha<=.005)return;
  V[] p=new V[4],q=new V[4];var center=f.center();for(int j=0;j<4;j++)p[j]=f.vertices()[j].sub(center).mul(s).rotX(rotation.x()).rotY(rotation.y()).rotZ(rotation.z()).add(center).add(off);
  V n=p[1].sub(p[0]).cross(p[2].sub(p[0])).norm().mul(.052*s);
  for(int j=0;j<4;j++)q[j]=p[j].sub(n);
  skin.quad(p[0],p[1],p[2],p[3],f.uv(),color(0xffffff,alpha));
  float[] original=f.uv();float[] reverse={original[6],original[7],original[4],original[5],original[2],original[3],original[0],original[1]};skin.quad(q[3],q[2],q[1],q[0],reverse,color(0xb8bccb,alpha));
  for(int j=0;j<4;j++){int k=(j+1)%4;material.quad(p[j],q[j],q[k],p[k],color(mix(tint,0x111023,.73),alpha));material.line(p[j],p[k],.004*s,color(tint,alpha*.70));}
 }
}
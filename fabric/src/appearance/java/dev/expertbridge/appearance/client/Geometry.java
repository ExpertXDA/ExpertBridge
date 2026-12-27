package dev.expertbridge.appearance.client;
import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import java.util.*;
import java.io.*;

final class Geometry {
 record V(double x,double y,double z){
  V add(V b){return new V(x+b.x,y+b.y,z+b.z);}
  V sub(V b){return new V(x-b.x,y-b.y,z-b.z);}
  V mul(double s){return new V(x*s,y*s,z*s);}
  V cross(V b){return new V(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x);}
  double dot(V b){return x*b.x+y*b.y+z*b.z;}
  double len(){return Math.sqrt(dot(this));}
  V norm(){double n=len();return n<1e-9?new V(0,1,0):mul(1/n);}
  V rotX(double a){return new V(x,y*Math.cos(a)-z*Math.sin(a),y*Math.sin(a)+z*Math.cos(a));}
  V rotY(double a){return new V(x*Math.cos(a)+z*Math.sin(a),y,-x*Math.sin(a)+z*Math.cos(a));}
  V rotZ(double a){return new V(x*Math.cos(a)-y*Math.sin(a),x*Math.sin(a)+y*Math.cos(a),z);}
  V lerp(V b,double s){return mul(1-s).add(b.mul(s));}
 }
 static V v(double x,double y,double z){return new V(x,y,z);}
 static final V ZERO=v(0,0,0);
 record Vertex(V p,float u,float v,int color){}
 static final class Mesh {
  boolean compact;
  // Append-only batches. The renderer may consume a mesh after the timeline
  // has returned, so each sampled frame retains ownership of its arrays.
  private static final class Batch {
   final float[] data;
   final int[] colors;
   int used;
   Batch next;
   Batch(int vertices){data=new float[vertices*5];colors=new int[vertices];}
   void put(V p,float u,float v,int color){
    int i=used*5;
    data[i]=(float)p.x;data[i+1]=(float)p.y;data[i+2]=(float)p.z;data[i+3]=u;data[i+4]=v;
    colors[used++]=color;
   }
  }
  private Batch first,last;
  private boolean solid=true;
  private Batch reserve(int alpha){
   solid&=alpha==255;
   if(last==null)first=last=new Batch(128);
   else if(last.used==last.colors.length)last=last.next=new Batch(512);
   return last;
  }
  // Local, per-frame deformation before submission. Never modify a submitted batch.
  void deform(AuraArt.Motion motion,double opacity){
   if(opacity<1||motion.eye!=null)solid=false;
   for(var batch=first;batch!=null;batch=batch.next)for(int i=0;i<batch.used;i++){
    int j=5*i;var d=batch.data;
    double x=d[j],y=d[j+1],z=d[j+2];
    double r=motion.radius*(1-.35*motion.sneak-.29*motion.sleep-.18*motion.swim);
    double back=(.12+.20*y)*motion.speed+.34*motion.flight;
    double dx=x*r-motion.vx*back,dz=z*r-motion.vz*back;
    double dy=y*motion.height*(1-.30*motion.sneak-.63*motion.sleep-.47*motion.swim-.49*motion.flight+.11*motion.fall)
      +.15*motion.jump+.07*motion.air+.11*motion.flight;
    if(motion.uneven&&y<.65)dy+=motion.ground(dx,dz)*(1-smooth(.03,.65,y));
    d[j]=(float)dx;d[j+1]=(float)dy;d[j+2]=(float)dz;
    double fade=opacity;
    if(motion.eye!=null){
     V offset=v(dx,dy,dz).sub(motion.eye);
     double len=offset.len();
     fade*=smooth(.42,1.08,len)*(1-smooth(.83,.974,offset.dot(motion.view)/Math.max(.001,len)));
    }
    int c=batch.colors[i];batch.colors[i]=(c&0xffffff)|((int)Math.clamp((c>>>24)*fade,0,255)<<24);
   }
  }
  private boolean installation;
  private boolean painted,studioPreview;
  void studioLight(){painted=true;}
  void fade(double factor){
   if(factor>=1)return;
   solid=false;
   for(var b=first;b!=null;b=b.next)for(int i=0;i<b.used;i++){
    int c=b.colors[i];b.colors[i]=(c&0xffffff)|((int)((c>>>24)*factor)<<24);
   }
  }
  void previewLighting(){installation=false;studioPreview=true;}
  void envelope(dev.expertbridge.appearance.common.Holograms.Kind kind,double scale,double alpha){
   installation=true;
   if(alpha<1)solid=false;
   for(var b=first;b!=null;b=b.next)for(int i=0;i<b.used;i++){
    int j=i*5;float[] d=b.data;
    double x=d[j]*scale,y=d[j+1]*scale,z=d[j+2]*scale;
    if(kind==dev.expertbridge.appearance.common.Holograms.Kind.IMPOSSIBLE_WINDOW){
     x=Math.clamp(x,-1.5,1.5);y=Math.clamp(y,-1.5,1.5);z=Math.clamp(z,-.75,.75);
    }else{
     double r=Math.sqrt(x*x+y*y+z*z);
     if(r>kind.radius){double f=kind.radius/r;x*=f;y*=f;z*=f;}
    }
    d[j]=(float)x;d[j+1]=(float)y;d[j+2]=(float)z;
    int c=b.colors[i];b.colors[i]=(c&0xffffff)|((int)((c>>>24)*alpha)<<24);
   }
  }
  int quads(){
   int vertices=0;
   for(var batch=first;batch!=null;batch=batch.next)vertices+=batch.used;
   return vertices/4;
  }
  List<Vertex> vertexSnapshot(){
   var result=new ArrayList<Vertex>();
   for(var batch=first;batch!=null;batch=batch.next)for(int i=0;i<batch.used;i++){
    int j=i*5;var d=batch.data;
    result.add(new Vertex(v(d[j],d[j+1],d[j+2]),d[j+3],d[j+4],batch.colors[i]));
   }
   return List.copyOf(result);
  }
  // The wardrobe has no world depth buffer beneath the pool. Clip in local
  // space before scheduling a draw, keeping UVs and vertex alpha at the cut.
  void clipToFloor(){
   var output=new Mesh();
   var polygon=new Vertex[8];
   for(var batch=first;batch!=null;batch=batch.next)for(int i=0;i<batch.used;i+=4){
    float[] d=batch.data;int j=i*5;
    if(Math.max(Math.max(d[j+1],d[j+6]),Math.max(d[j+11],d[j+16]))<0)continue;
    if(Math.min(Math.min(d[j+1],d[j+6]),Math.min(d[j+11],d[j+16]))>=0){
     var target=output.reserve((batch.colors[i]&batch.colors[i+1]&batch.colors[i+2]&batch.colors[i+3])>>>24);
     System.arraycopy(d,j,target.data,target.used*5,20);
     System.arraycopy(batch.colors,i,target.colors,target.used,4);
     target.used+=4;continue;
    }
    int size=0;
    for(int k=0;k<4;k++){
     int prev=(k+3)%4,a=j+prev*5,b=j+k*5;
     float y0=d[a+1],y1=d[b+1];
     if((y0<0&&y1>0)||(y0>0&&y1<0)){
      float t=y0/(y0-y1);
      int c0=batch.colors[i+prev],c1=batch.colors[i+k];
      int opacity=Math.round((c0>>>24)*(1-t)+(c1>>>24)*t);
      polygon[size++]=new Vertex(v(d[a]+(d[b]-d[a])*t,0,d[a+2]+(d[b+2]-d[a+2])*t),
       d[a+3]+(d[b+3]-d[a+3])*t,d[a+4]+(d[b+4]-d[a+4])*t,opacity<<24|mix(c0,c1,t));
     }
     if(y1>=0)polygon[size++]=new Vertex(v(d[b],y1,d[b+2]),d[b+3],d[b+4],batch.colors[i+k]);
    }
    for(int k=1;k+1<size;k+=2){
     Vertex a=polygon[0],b=polygon[k],c=polygon[k+1],z=polygon[Math.min(k+2,size-1)];
     var target=output.reserve((a.color&b.color&c.color&z.color)>>>24);
     target.put(a.p,a.u,a.v,a.color);target.put(b.p,b.u,b.v,b.color);
     target.put(c.p,c.u,c.v,c.color);target.put(z.p,z.u,z.v,z.color);
    }
   }
   first=output.first;last=output.last;solid=output.solid;
  }
  private static final float[] UNIT_UV={0,0,1,0,1,1,0,1};
  void quad(V a,V b,V c,V d,int color){quad(a,b,c,d,UNIT_UV,color);}
  void quad(V a,V b,V c,V d,float[] uv,int color){
   if((color>>>24)==0)return;
   var batch=reserve(color>>>24);
   batch.put(a,uv[0],uv[1],color);batch.put(b,uv[2],uv[3],color);
   batch.put(c,uv[4],uv[5],color);batch.put(d,uv[6],uv[7],color);
  }
  void quadColors(V a,V b,V c,V d,float[] uv,int[] colors){
   if(((colors[0]|colors[1]|colors[2]|colors[3])&0xff000000)==0)return;
   var batch=reserve((colors[0]&colors[1]&colors[2]&colors[3])>>>24);
   batch.put(a,uv[0],uv[1],colors[0]);batch.put(b,uv[2],uv[3],colors[1]);
   batch.put(c,uv[4],uv[5],colors[2]);batch.put(d,uv[6],uv[7],colors[3]);
  }
  void triangle(V a,V b,V c,int color){quad(a,b,c,c,color);}
  void glint(PoseStack poses,OrderedSubmitNodeCollector collector){
   if(first==null)return;
   collector.submitCustomGeometry(poses,RenderTypes.armorEntityGlint(),(pose,consumer)->{
    for(var batch=first;batch!=null;batch=batch.next)for(int j=0;j<batch.used;j++){
     int i=j*5;var v=batch.data;
     consumer.addVertex(pose.pose(),v[i],v[i+1],v[i+2]).setUv(v[i]*.72f+v[i+2]*.34f,v[i+1]*.72f);
    }
   });
  }
  void submit(PoseStack poses,OrderedSubmitNodeCollector collector,Identifier texture){submit(poses,collector,texture,false);}
  void submit(PoseStack poses,OrderedSubmitNodeCollector collector,Identifier texture,boolean emissive){submit(poses,collector,texture,emissive,15728880);}
  void submit(PoseStack poses,OrderedSubmitNodeCollector collector,Identifier texture,boolean emissive,int packedLight){
   if(first==null)return;
   boolean opaque=solid&&compact&&texture.equals(Timeline.WHITE);
   var type=emissive?RenderTypes.eyes(texture):opaque?RenderTypes.entityCutoutNoCull(texture):RenderTypes.entityTranslucent(texture);
   collector.submitCustomGeometry(poses,type,(pose,consumer)->{
    var normal=new org.joml.Vector3f();
    var m=pose.pose();
    float xx=m.m00(),xy=m.m10(),xz=m.m20(),tx=m.m30();
    float yx=m.m01(),yy=m.m11(),yz=m.m21(),ty=m.m31();
    float zx=m.m02(),zy=m.m12(),zz=m.m22(),tz=m.m32();
    for(var batch=first;batch!=null;batch=batch.next){
     float[] v=batch.data;
     for(int i=0;i<batch.used;i+=4){
      int a=i*5;
      normal.set(v[a+5]-v[a],v[a+6]-v[a+1],v[a+7]-v[a+2])
       .cross(v[a+10]-v[a],v[a+11]-v[a+1],v[a+12]-v[a+2]);
      if(normal.lengthSquared()<1e-20f)normal.set(0,1,0);else normal.normalize();
      if(painted){
       // Undo the per-face sign in Minecraft's entity shader for mirrored
       // and double sided panels. The wardrobe projection is orthographic.
       float u=v[a+5]-v[a],w=v[a+6]-v[a+1],h=v[a+7]-v[a+2];
       float dx=xx*u+xy*w+xz*h,dy=yx*u+yy*w+yz*h,dz=zx*u+zy*w+zz*h;
       u=v[a+10]-v[a];w=v[a+11]-v[a+1];h=v[a+12]-v[a+2];
       float ex=xx*u+xy*w+xz*h,ey=yx*u+yy*w+yz*h,ez=zx*u+zy*w+zz*h;
       float nx=dy*ez-dz*ey,ny=dz*ex-dx*ez,nz=dx*ey-dy*ex;
       float x=v[a],y=v[a+1],z=v[a+2];
       float toward=studioPreview?nz:-(nx*(xx*x+xy*y+xz*z+tx)+ny*(yx*x+yy*y+yz*z+ty)+nz*(zx*x+zy*y+zz*z+tz));
       float sign=toward<0?-1:1;
       normal.set(normal.x*.19f,sign,normal.z*.19f).normalize();
      }else if(installation)normal.set(normal.x*.24f,1,normal.z*.24f).normalize();else pose.transformNormal(normal,normal);
      for(int j=i;j<i+4;j++,a+=5){
       float x=v[a],y=v[a+1],z=v[a+2];
       consumer.addVertex(xx*x+xy*y+xz*z+tx,yx*x+yy*y+yz*z+ty,zx*x+zy*y+zz*z+tz,
        batch.colors[j],v[a+3],v[a+4],OverlayTexture.NO_OVERLAY,packedLight,normal.x,normal.y,normal.z);
      }
     }
    }
   });
  }
  void box(V pos,V half,V rot,int color){
   if(half.x<=.0001||half.y<=.0001||half.z<=.0001)return;
   V[] b=new V[8];
   for(int i=0;i<8;i++)b[i]=v((i&1)==0?-half.x:half.x,(i&2)==0?-half.y:half.y,(i&4)==0?-half.z:half.z).rotX(rot.x).rotY(rot.y).rotZ(rot.z).add(pos);
   int[][] f={{0,2,3,1},{4,5,7,6},{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3}};
   for(int i=0;i<6;i++){int[] q=f[i];quad(b[q[0]],b[q[1]],b[q[2]],b[q[3]],shade(color,.65+.07*i));}
  }
  void tube(List<V> path,double[] radii,int sides,int color){
   if(path.size()<2||radii.length!=path.size())return;
   if((color>>>24)==0)return;
   if(compact){
    sides=Math.min(3,sides);
    if(path.size()>15){
     // Sample radius and centre together, keeping both endpoints and the taper.
     var reduced=new ArrayList<V>(15);var widths=new double[15];
     for(int i=0;i<=14;i++){
      int index=(int)Math.round(i*(path.size()-1)/14d);
      reduced.add(path.get(index));widths[i]=radii[index];
     }
     path=reduced;radii=widths;
    }
   }
   V[][] rings=new V[path.size()][sides];
   V previous=null;
   for(int i=0;i<path.size();i++){
    V t=path.get(Math.min(i+1,path.size()-1)).sub(path.get(Math.max(0,i-1))).norm();
    V guide=Math.abs(t.y)<.85?v(0,1,0):v(1,0,0);
    V a=previous==null?t.cross(guide):previous.sub(t.mul(t.dot(previous)));
    if(a.len()<1e-6)a=t.cross(guide);
    a=a.norm();previous=a;
    V b=t.cross(a).norm();
    for(int j=0;j<sides;j++){double theta=j*Math.PI*2/sides;rings[i][j]=path.get(i).add(a.mul(Math.cos(theta)*radii[i])).add(b.mul(Math.sin(theta)*radii[i]));}
   }
   for(int i=0;i<path.size()-1;i++)for(int j=0;j<sides;j++){int k=(j+1)%sides;quad(rings[i][j],rings[i][k],rings[i+1][k],rings[i+1][j],shade(color,.73+.27*Math.sin(j*Math.PI/sides)));}
  }
  void line(V a,V b,double w,int color){tube(List.of(a,b),new double[]{w,w},4,color);}
  void ring(V center,double radius,double thickness,double degrees,int steps,int color){
   if(compact)steps=Math.min(steps,14);
   var pts=new ArrayList<V>(steps+1);double[] rad=new double[steps+1];Arrays.fill(rad,thickness);
   for(int j=0;j<=steps;j++){double a=j*degrees/steps;pts.add(center.add(v(Math.cos(a)*radius,0,Math.sin(a)*radius)));}
   tube(pts,rad,4,color);
  }
  void disc(V center,double radius,double time,int steps,int color){
   for(int j=0;j<steps;j++){
    double a=2*Math.PI*j/steps,b=2*Math.PI*(j+1)/steps;
    double ra=radius*(1+.12*Math.sin(a*5+time*3)+.07*Math.cos(a*9-time*2)),rb=radius*(1+.12*Math.sin(b*5+time*3)+.07*Math.cos(b*9-time*2));
    V x=center.add(v(ra*Math.cos(a),.015*Math.sin(a*4+time*4),ra*Math.sin(a)));
    V y=center.add(v(rb*Math.cos(b),.015*Math.sin(b*4+time*4),rb*Math.sin(b)));
    triangle(center,x,y,shade(color,.8+.2*Math.sin(a*3+time)));
   }
  }
  /** A closed, shallow viscous surface. Concentric rings carry moving pressure waves,
   * angular irregularity changes continuously; the lower edge is actual geometry. */
  void pond(V at,double radius,double t,int rings,int sides,int color){
   if(radius<.001)return;
   if(compact){rings=Math.min(rings,3);sides=Math.min(sides,14);}
   V[][] points=new V[rings+1][sides];
   for(int r=0;r<=rings;r++)for(int j=0;j<sides;j++){
    double f=r/(double)rings,a=j*Math.PI*2/sides,dist=radius*f*(1+.11*Math.sin(a*5+t*3)+.055*Math.cos(a*11-t*4));
    double y=.012+.044*Math.sin(f*Math.PI)*Math.sin(f*14-t*6+a*2)+.021*(1-f)+.025*Math.pow(f,5);
    points[r][j]=at.add(v(Math.cos(a)*dist,y,Math.sin(a)*dist));
   }
   for(int r=0;r<rings;r++)for(int j=0;j<sides;j++){
    int k=(j+1)%sides;V a=points[r][j],b=points[r+1][j],c=points[r+1][k],d=points[r][k];
    V n=b.sub(a).cross(c.sub(a)).norm();
    double shine=Math.pow(Math.max(0,n.dot(v(-.3,.9,-.25).norm())),4)*.52;
    quad(a,b,c,d,shade(color,.45+shine+.07*Math.sin(r*2-t*4+j*.4)));
   }
   for(int j=0;j<sides;j++){int k=(j+1)%sides;var a=points[rings][j];var b=points[rings][k];quad(a,b,v(b.x(),at.y(),b.z()),v(a.x(),at.y(),a.z()),shade(color,.55));}
  }
  void spark(V p,double size,int color){
   if(size<.001)return;
   V a=v(size,0,0),b=v(0,size,0),c=v(0,0,size);
   quad(p.sub(a),p.sub(b),p.add(a),p.add(b),color);
   quad(p.sub(c),p.sub(b),p.add(c),p.add(b),color);
   quad(p.sub(a),p.sub(c),p.add(a),p.add(c),color);
  }
  void halo(V p,double size,int color){
   if(size<.001)return;
   V a=v(size,size,0),b=v(size,-size,0);
   quad(p.sub(a),p.add(b),p.add(a),p.sub(b),color);
   V c=v(0,size,size),d=v(0,-size,size);
   quad(p.sub(c),p.add(d),p.add(c),p.sub(d),color);
  }
  // Immutable unit patches are shared by all instances. Only the transformed batch belongs to the submitted frame.
  private record Patch(V a,V b,V c,V d,float[] uv,double factor){}
  private static final Map<Integer,Patch[]> BALLS=new java.util.concurrent.ConcurrentHashMap<>();
  private static Patch[] unitSphere(int rings,int sides){
   Patch[] patches=new Patch[rings*sides];
   for(int i=0;i<rings;i++)for(int j=0;j<sides;j++){
    double u=(double)j/sides,u2=(double)(j+1)/sides,vv=(double)i/rings,v2=(double)(i+1)/rings;
    V a=spherical(u,vv);
    patches[i*sides+j]=new Patch(a,spherical(u2,vv),spherical(u2,v2),spherical(u,v2),
     new float[]{(float)u,(float)vv,(float)u2,(float)vv,(float)u2,(float)v2,(float)u,(float)v2},
     .45+.55*Math.max(0,a.norm().dot(v(-.45,.8,-.4).norm())));
   }
   return patches;
  }
  void sphere(V at,double radius,int rings,int sides,int color){sphere(at,radius,rings,sides,color,0);}
  void sphere(V at,double radius,int rings,int sides,int color,double fill){
   if(radius<.001||rings<1||sides<1)return;
   if(compact){rings=Math.min(rings,4);sides=Math.min(sides,6);}
   Patch[] patches=rings>24||sides>36?unitSphere(rings,sides):BALLS.computeIfAbsent(rings*64+sides,key->unitSphere(key/64,key%64));
   for(var q:patches)quad(q.a.mul(radius).add(at),q.b.mul(radius).add(at),q.c.mul(radius).add(at),q.d.mul(radius).add(at),q.uv,shade(color,q.factor+(1-q.factor)*fill));
  }
  private static V spherical(double u,double v){double a=u*Math.PI*2,b=v*Math.PI;return Geometry.v(Math.sin(b)*Math.cos(a),Math.cos(b),Math.sin(b)*Math.sin(a));}
  // The two jewellery assets use four rings around a cut prism. Tint the
  // actual facets from violet at the root to ice at the crown. A narrow
  // specular reflection moves across adjacent planes before fracture.
  void gem(Mesh highlights,String name,V at,V scale,V rot,int rgb,double opacity,double clock){
   if(opacity<.004)return;
   V key=v(Math.cos(clock),.52,Math.sin(clock)).norm();
   for(var part:Assets.get(name)){
    V[] vs=part.vertices(),p=new V[vs.length];
    for(int i=0;i<p.length;i++){
     V u=vs[i];p[i]=v(u.x*scale.x,u.y*scale.y,u.z*scale.z).rotX(rot.x).rotY(rot.y).rotZ(rot.z).add(at);
    }
    for(var face:part.faces()){
     V a=p[face[0]],b=p[face[1]],c=p[face[2]],d=face.length==4?p[face[3]]:c;
     V n=b.sub(a).cross(c.sub(a)).norm();
     double shine=Math.pow(Math.max(0,n.dot(key)),9);
     double plane=.5+.5*Math.sin(n.x*3.5+n.z*2.6+n.y);
     int tint=mix(0x7647bd,rgb,.23+.77*plane);
     int[] colors=new int[4];
     for(int j=0;j<4;j++){
      double h=vs[face[Math.min(face.length-1,j)]].y;
      colors[j]=color(mix(tint,0xe0fcff,.56*h*h+.38*shine),opacity);
     }
     quadColors(a,b,c,d,UNIT_UV,colors);
     if(!compact&&shine>.035&&face.length==4){
      V shift=n.mul(.002);
      highlights.quad(a.add(shift),b.add(shift),c.add(shift),d.add(shift),color(0xb0eaff,.6*shine*opacity));
     }
    }
    int sides=p.length/4;
    if(!compact&&scale.y>.15)for(int i=0;i<sides;i+=2){
     V shoulder=p[2*sides+i],tip=p[3*sides+i];
     highlights.line(shoulder,tip,.004*scale.y+.0015,color(0xe9faff,.68*opacity));
    }
   }
  }
  // The cut stones keep a violet transmitted colour on shadowed facets.
  // Only planes facing the key get a second, slightly raised luminous facet.
  void shard(Mesh specular,String name,V at,V scale,V rot,int rgb,double opacity,double clock){
   if(opacity<.004||scale.y<.001)return;
   V key=v(.69*Math.cos(clock),.78,.69*Math.sin(clock)).norm();
   for(Part part:Assets.get(name)){
    V[] vs=part.vertices,p=new V[vs.length];
    for(int i=0;i<vs.length;i++){
     V u=vs[i];p[i]=v(u.x*scale.x,u.y*scale.y,u.z*scale.z).rotX(rot.x).rotY(rot.y).rotZ(rot.z).add(at);
    }
    for(int[] f:part.faces){
     V a=p[f[0]],b=p[f[1]],c=p[f[2]],d=f.length==4?p[f[3]]:c;
     V n=b.sub(a).cross(c.sub(a)).norm();
     double lambert=.5+.5*n.dot(key);
     double flash=Math.pow(lambert,12);
     int base=mix(0x653aba,rgb,.22+.76*lambert);
     int bright=mix(base,0xdaffff,.08+.29*Math.abs(n.y)+.56*flash);
     quad(a,b,c,d,color(bright,opacity));
     if(!compact&&lambert>.38){
      V delta=n.mul(.0015*scale.y);
      specular.quad(a.add(delta),b.add(delta),c.add(delta),d.add(delta),
       color(mix(0x835cff,0xe6ffff,lambert),opacity*(.18+.62*flash)*smooth(.38,.60,lambert)));
     }
    }
   }
  }
  void authored(String name,V at,V scale,V rot,int color){
   for(Part part:Assets.get(name)){
    V[] vs=part.vertices;V[] p=new V[vs.length];
    for(int i=0;i<vs.length;i++){var q=vs[i];p[i]=v(q.x*scale.x,q.y*scale.y,q.z*scale.z).rotX(rot.x).rotY(rot.y).rotZ(rot.z).add(at);}
    int i=0;
    for(int[] face:part.faces){V normal=p[face[1]].sub(p[face[0]]).cross(p[face[2]].sub(p[face[0]])).norm();int col=shade(color,.42+.58*Math.max(0,normal.dot(v(-.4,.72,.56).norm())));i++;if(face.length==3)triangle(p[face[0]],p[face[1]],p[face[2]],col);else if(face.length==4)quad(p[face[0]],p[face[1]],p[face[2]],p[face[3]],col);else for(int j=1;j<face.length-1;j++)triangle(p[face[0]],p[face[j]],p[face[j+1]],col);}
   }
  }
 }
 record Part(V[] vertices,int[][] faces){}
 static final class Assets{
  private static final Map<String,List<Part>> all=new HashMap<>();
  static List<Part> get(String name){return all.computeIfAbsent(name,Assets::load);}
  static void clear(){all.clear();}
  static List<Part> load(String name){
   try(var stream=AppearanceLibrary.open(name+".json")){
    if(stream==null)throw new IllegalArgumentException("Missing asset "+name);
    var parts=JsonParser.parseReader(new InputStreamReader(stream,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("parts");
    var out=new ArrayList<Part>();
    for(var elem:parts){var part=elem.getAsJsonObject();var vv=part.getAsJsonArray("vertices");var ff=part.getAsJsonArray("faces");V[] vs=new V[vv.size()];int[][] fs=new int[ff.size()][];
     for(int i=0;i<vs.length;i++){var a=vv.get(i).getAsJsonArray();vs[i]=v(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());}
     for(int i=0;i<fs.length;i++){var a=ff.get(i).getAsJsonArray();fs[i]=new int[a.size()];for(int j=0;j<a.size();j++)fs[i][j]=a.get(j).getAsInt();}
     out.add(new Part(vs,fs));
    }return List.copyOf(out);
   }catch(IOException e){throw new UncheckedIOException(e);}
  }
 }
 static int color(int rgb,double alpha){return ((int)(Math.clamp(alpha,0,1)*255)<<24)|(rgb&0xffffff);}
 static int shade(int argb,double f){return (argb&0xff000000)|((int)Math.clamp((argb>>16&255)*f,0,255)<<16)|((int)Math.clamp((argb>>8&255)*f,0,255)<<8)|(int)Math.clamp((argb&255)*f,0,255);}
 static int mix(int a,int b,double t){t=Math.clamp(t,0,1);return ((int)((a>>16&255)*(1-t)+(b>>16&255)*t)<<16)|((int)((a>>8&255)*(1-t)+(b>>8&255)*t)<<8)|(int)((a&255)*(1-t)+(b&255)*t);}
 static double smooth(double a,double b,double t){double x=Math.clamp((t-a)/(b-a),0,1);return x*x*(3-2*x);}
 static double rand(long seed,int i,int lane){long x=seed+0x9e3779b97f4a7c15L*(i*17L+lane+1);x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;x=(x^(x>>>27))*0x94d049bb133111ebL;return ((x^(x>>>31))>>>11)*0x1.0p-53;}
 static V randomVec(long seed,int i){return v(rand(seed,i,0)*2-1,rand(seed,i,1)*2-1,rand(seed,i,2)*2-1);}
}
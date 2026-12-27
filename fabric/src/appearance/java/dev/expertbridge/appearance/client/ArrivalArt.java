package dev.expertbridge.appearance.client;

import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.BodyMesh.*;
import dev.expertbridge.appearance.client.Geometry.V;
import dev.expertbridge.appearance.client.Geometry.Mesh;

/** Physical shapes shared by the five entrance clips.
 * Every structural element is a closed mesh or a continuously clipped original skin polygon.
 * No camera-facing planes for the primary silhouette, and no mesh replacement at a phase boundary. */
final class ArrivalArt {
 private static final V KEY=v(-.42,.78,.46).norm();
 static final double TAU=Math.PI*2;
 static V polar(double a,double r,double y){return v(r*Math.cos(a),y,r*Math.sin(a));}
 static double ease(double a,double b,double t){return smooth(a,b,t);}
 static int lit(int col,V a,V b,V c){return shade(col,.56+.44*Math.max(0,b.sub(a).cross(c.sub(a)).norm().dot(KEY)));}
 static void face(Mesh m,V a,V b,V c,V d,int col){m.quad(a,b,c,d,lit(col,a,b,c));}
 static void tri(Mesh m,V a,V b,V c,int col){m.triangle(a,b,c,lit(col,a,b,c));}

 /** Stable transported cross-section: no hard axis switch at near-vertical tangents. */
 static List<V> reducePath(List<V> path,int segments){
  if(path.size()<=segments+1)return path;
  var result=new ArrayList<V>(segments+1);
  for(int k=0;k<=segments;k++)result.add(path.get((k*(path.size()-1)+segments/2)/segments));
  return result;
 }
 static void ribbon(Mesh m,List<V> path,double width,double thickness,double twist,int color){
  if(m.compact)path=reducePath(path,9);
  if(path.size()<2||width<.0005||thickness<.0004||(color>>>24)==0)return;
  V[][] rings=new V[path.size()][4];V previous=null;
  for(int i=0;i<path.size();i++){
   V t=path.get(Math.min(path.size()-1,i+1)).sub(path.get(Math.max(0,i-1))).norm();
   V n=previous==null?(Math.abs(t.dot(v(0,1,0)))<.9?v(0,1,0):v(1,0,0)):previous;
   V projected=n.sub(t.mul(n.dot(t)));if(projected.len()<.0001)projected=v(0,0,1).sub(t.mul(t.z()));
   n=projected.norm();previous=n;V b=t.cross(n).norm();double u=i/(double)(path.size()-1),a=twist*u;
   V x=n.mul(Math.cos(a)).add(b.mul(Math.sin(a))),y=t.cross(x).norm();double taper=.09+.91*Math.pow(Math.sin(Math.PI*u),.58);
   x=x.mul(width*taper);y=y.mul(thickness*taper);V at=path.get(i);
   rings[i][0]=at.sub(x).sub(y);rings[i][1]=at.add(x).sub(y);rings[i][2]=at.add(x).add(y);rings[i][3]=at.sub(x).add(y);
  }
  for(int i=0;i<rings.length-1;i++)for(int j=0;j<4;j++){int k=(j+1)%4;face(m,rings[i][j],rings[i][k],rings[i+1][k],rings[i+1][j],color);}
  face(m,rings[0][3],rings[0][2],rings[0][1],rings[0][0],color);var end=rings[rings.length-1];face(m,end[0],end[1],end[2],end[3],color);
 }

 /** A closed tapering organic tendril, with an intentionally asymmetrical six/eight-sided section. */
 static void tendril(Mesh m,Mesh rim,List<V> path,double radius,double spin,int sides,int col,double glow){
  if(m.compact){path=reducePath(path,7);sides=Math.min(4,sides);}
  if(path.size()<2||radius<.0005)return;double[] radii=new double[path.size()];
  for(int i=0;i<radii.length;i++){double f=i/(double)(radii.length-1);radii[i]=radius*(.07+.93*Math.pow(1-f,.80))*(.91+.09*Math.sin(f*12+spin));}
  V[][] rings=new V[path.size()][sides];V previous=null;
  for(int i=0;i<path.size();i++){double u=i/(double)(path.size()-1);V t=path.get(Math.min(i+1,path.size()-1)).sub(path.get(Math.max(0,i-1))).norm();
   V n=previous==null?(Math.abs(t.y())<.9?v(0,1,0):v(1,0,0)):previous;V p=n.sub(t.mul(n.dot(t)));if(p.len()<.0001)p=v(0,0,1).sub(t.mul(t.z()));n=p.norm();previous=n;V b=t.cross(n).norm();
   for(int j=0;j<sides;j++){double a=j*TAU/sides+u*.36+spin;rings[i][j]=path.get(i).add(n.mul(Math.cos(a)*radii[i])).add(b.mul(Math.sin(a)*radii[i]*.80));}
  }
  for(int i=0;i<rings.length-1;i++)for(int j=0;j<sides;j++){int k=(j+1)%sides;face(m,rings[i][j],rings[i][k],rings[i+1][k],rings[i+1][j],shade(col,.78+.22*Math.sin((j+.5)*Math.PI/sides)));}
  for(int j=0;j<sides;j++){int k=(j+1)%sides;tri(m,path.getFirst(),rings[0][k],rings[0][j],col);tri(m,path.getLast(),rings[rings.length-1][j],rings[rings.length-1][k],col);}
  if(glow>.005){var highlight=new ArrayList<V>();for(int i=0;i<rings.length;i++)highlight.add(rings[i][(int)(Math.abs(spin)*3)%sides].lerp(path.get(i),-.018));ribbon(rim,highlight,.008*radius/.12,.003,0,color(0x9ca8d0,glow));}
 }

 /** A pressure wave with actual thick raised lobes, not a floating flat disc. */
 static void pool(Mesh m,V at,double radius,double height,double t,int sides,int col){
  if(radius<.002||height<.001)return;
  int rings=m.compact?2:5;if(m.compact)sides=Math.min(14,sides);V[][] top=new V[rings+1][sides];
  for(int i=0;i<=rings;i++){double f=i/(double)rings;
   for(int j=0;j<sides;j++){double a=j*TAU/sides,rr=radius*f*(1+.075*Math.sin(a*5+t*2)+.035*Math.sin(a*9-t*3));
    double y=height*(.18+.65*(1-f*f)+.20*Math.sin(f*11-t*5+a*2)*Math.sin(f*Math.PI));top[i][j]=at.add(polar(a,rr,y));}}
  for(int i=0;i<rings;i++)for(int j=0;j<sides;j++){int k=(j+1)%sides;int c=shade(col,.82+.18*Math.sin(t*3+i*1.6+j*.4));face(m,top[i][j],top[i][k],top[i+1][k],top[i+1][j],c);}
  for(int j=0;j<sides;j++){int k=(j+1)%sides;V a=top[rings][j],b=top[rings][k],c=v(b.x(),at.y(),b.z()),d=v(a.x(),at.y(),a.z());face(m,a,b,c,d,shade(col,.64));tri(m,at,d,c,col);}
 }

 /** Clipping a moving front preserves skin UV positions and excludes coincident transparent faces. */
 static void body(Timeline.Layer l,List<Surface> all,double formed,double revealed,int rgb){
  bodyRange(l,all,formed,revealed,rgb,-.65,2.8);
 }
 static void bodyRange(Timeline.Layer l,List<Surface> all,double formed,double revealed,int rgb,double low,double high){
  bodyRange(l,l.g,all,formed,revealed,rgb,low,high);
 }
 static void bodyTextured(Timeline.Layer l,List<Surface> all,double formed,double revealed,int rgb){
  bodyRange(l,l.p,all,formed,revealed,rgb,-.65,2.8);
 }
 private static void bodyRange(Timeline.Layer l,Mesh material,List<Surface> all,double formed,double revealed,int rgb,double low,double high){
  double grow=low+(high-low)*Math.clamp(formed,0,1),skinY=revealHeight(revealed);
  if(formed<=0)return;
  for(var f:all){
   List<UVertex> polygon=polygon(f);
   if(formed<1)polygon=clip(polygon,1,grow,false);
   if(polygon.size()<3)continue;
   List<UVertex> restored=revealed<=0?List.of():revealed>=1?polygon:clip(polygon,1,skinY,false);
   if(restored.size()>=3)drawPoly(l.b,new Poly(restored),ZERO,ZERO,ZERO,1,0xffffff,1,0);
   if(f.mask()!=0||revealed>=1)continue;
   List<UVertex> remaining=revealed<=0?polygon:clip(polygon,1,skinY,true);
   if(remaining.size()<3)continue;
   int shaded=shade(rgb,.74+.26*Math.max(0,normal(f).dot(KEY)));
   drawPoly(material,new Poly(remaining),ZERO,ZERO,ZERO,1,shaded,1,0);
  }
 }

 /** Pointed curved crystal shell sections, each with a closed inner surface, thickness and bevel. */
 static void shell(Mesh m,Mesh light,V center,double a,double radius,double height,double opening,double tilt,double contraction,int rgb,double opacity){
  if(radius<.004||height<.004||contraction<.002)return;
  V outward=polar(a,1,0);V side=polar(a+Math.PI/2,1,0);
  V base=center.add(outward.mul(opening*.85));int rows=4,cols=4;
  V[][] front=new V[rows+1][cols+1],back=new V[rows+1][cols+1];
  for(int i=0;i<=rows;i++){double u=i/(double)rows,shape=.065+.935*(1-Math.abs(2*u-1));
   double y=(u-.5)*height;double bow=radius*(.22+.78*shape);
   for(int j=0;j<=cols;j++){double w=j/(double)cols*2-1;
    double taper=shape*(1-.12*Math.abs(w));double z=bow*(1-.25*w*w)+.045*shape*(1-Math.abs(w));
    V local=v(w*radius*.50*taper,y,z).mul(contraction).rotX(-tilt);
    V p=base.add(side.mul(local.x())).add(v(0,local.y(),0)).add(outward.mul(local.z()));
    front[i][j]=p;back[i][j]=p.sub(outward.mul((.025+.055*shape)*contraction));
   }}
  int col=color(rgb,opacity);
  for(int i=0;i<rows;i++)for(int j=0;j<cols;j++){
   face(m,front[i][j],front[i+1][j],front[i+1][j+1],front[i][j+1],shade(col,.83+.17*Math.sin((j+.5)*Math.PI/cols)));
   face(m,back[i][j+1],back[i+1][j+1],back[i+1][j],back[i][j],shade(col,.64));}
  for(int i=0;i<rows;i++){face(m,front[i][0],back[i][0],back[i+1][0],front[i+1][0],shade(col,.71));face(m,front[i+1][cols],back[i+1][cols],back[i][cols],front[i][cols],col);}
  for(int j=0;j<cols;j++){face(m,front[0][j],front[0][j+1],back[0][j+1],back[0][j],col);face(m,front[rows][j+1],front[rows][j],back[rows][j],back[rows][j+1],col);}
  var edge=new ArrayList<V>();for(int i=0;i<=rows;i++)edge.add(front[i][cols/2]);ribbon(light,edge,.008*contraction,.003*contraction,0,color(0xc9f3ff,opacity*.88));
 }
 /** Pose skin and armor use a shared height reveal. */
 static double revealHeight(double amount){return -.65+3.45*Math.clamp(amount,0,1);}
}

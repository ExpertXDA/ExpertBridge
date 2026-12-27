package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;

final class TrailPath {
 record Stance(double yaw,double head,double pitch,double swing,double lean,double lift){}
 record Knot(V at,V side,V dir,double born,double dist,double pressure,double radius,int id,int strip,
             Stance pose,boolean air,boolean wet,boolean land,double life){}
 static final V UP=v(0,1,0);
 final Trails.Def d;
 final Knot[] points;
 int head,size,sequence,strip;
 V last,normal,direction;
 double distance,carry,speed,when=-10,freeze=-1,lastMove=-10;
 boolean flying,paused,reverse;
 TrailPath(Trails.Def def){d=def;points=new Knot[def.count()];}
 Knot get(int i){return points[(head+i)%points.length];}
 double length(){return size>1?get(size-1).dist-get(0).dist:0;}
 void reset(){
  Arrays.fill(points,null);head=size=0;carry=distance=speed=0;last=direction=normal=null;
  when=lastMove=-10;freeze=-1;reverse=flying=false;strip++;
 }
 void pop(){points[head]=null;head=(head+1)%points.length;size--;}
 void cut(){strip++;normal=direction=null;carry=0;}
 boolean freeze(double t,boolean rewind){
  int alive=0;
  for(int i=0;i<size;i++)if(t-get(i).born()<get(i).life())alive++;
  if(freeze>=0||alive<(rewind?1:d.minimum())||!rewind&&d.ribbon()&&length()<3)return false;
  freeze=t;reverse=rewind;return true;
 }
 static Vec3 vec(V a){return new Vec3(a.x(),a.y(),a.z());}
 static V pt(Vec3 p){return v(p.x,p.y,p.z);}
 static boolean clear(Player p,V a,V b){
  return p==null||p.level().clip(new ClipContext(vec(a),vec(b),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()==HitResult.Type.MISS;
 }
 static double height(Player p,V at){
  var hit=p.level().clip(new ClipContext(vec(at).add(0,.56,0),vec(at).add(0,-.64,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,p));
  return hit.getType()==HitResult.Type.MISS?Double.NaN:hit.getLocation().y;
 }
 static V side(V dir,V old,boolean air){
  V lateral=UP.cross(dir);
  if(air&&old!=null||lateral.len()<.001){
   V prev=old==null?v(1,0,0):old;
   V projected=prev.sub(dir.mul(prev.dot(dir)));
   if(projected.len()>.001)lateral=projected;
  }
  if(old!=null&&old.dot(lateral)<0)lateral=lateral.mul(-1);
  return lateral.norm();
 }
 void step(Player p,double t,V pos,Stance pose,boolean air,boolean wet,boolean hide){
  if(last!=null&&pos.sub(last).len()>5)reset();
  if(freeze>=0){last=pos;return;}
  double len=last==null?0:pos.sub(last).len();
  distance+=len;
  int maxLen=air?d.flight():d.ground();
  while(size>0&&(t-get(0).born>=get(0).life||distance-get(0).dist>maxLen))pop();
  V delta=last==null?ZERO:pos.sub(last);last=pos;
  if(hide||len<.005){if(hide&&!paused)cut();paused=hide;speed*=.75;return;}
  paused=false;lastMove=t;
  V dir=delta.norm();
  double turn=direction==null?0:1-clamp(direction.dot(dir),-1,1);
  boolean land=flying&&!air;
  if(turn>1.8||size>0&&t-when>1.2)cut();
  normal=side(dir,normal,air);direction=dir;flying=air;
  double impulse=abs(speed-len);speed+=(len-speed)*.37;
  carry+=len;
  boolean echo=d.shape()==Trails.Shape.ECHO;
  if(echo&&t-when<clamp(.66-.79*speed,.35,.65))return;
  if(d.foot()&&!land&&carry<(air?.77:clamp(.63+(d.shape()==Trails.Shape.BLOOM?3.47:1.75)*speed,.78,1.69)))return;
  if(d.ribbon()&&!land&&turn<.06&&carry<.12)return;
  double pressure=clamp(.54+.74*turn+1.24*impulse-.61*min(air?.46:1,speed)+.26*sin(distance*1.48)+.09*sin(distance*3.75)+(land?.65:0),.06,1);
  double radius=d.shape()==Trails.Shape.MOON?.44:.34;
  V at=pos;
  if(d.foot()&&!air&&!wet){
   at=at.add(normal.mul((sequence%2==0?1:-1)*.145));
   if(p!=null){
    double y=height(p,at);
    if(!Double.isFinite(y)||abs(y-at.y())>.51)return;
    at=v(at.x(),y,at.z());
    for(int i=0;i<4;i++){
     double h=height(p,at.add(AuraArt.polar(i*PI/2,radius,0)));
     if(!Double.isFinite(h)||abs(h-y)>.08){radius*=.52;break;}
    }
   }
  }
  if(!echo){
   double lift=air||wet?.45:d.foot()?.022:d.shape()==Trails.Shape.INK?.047:.21;
   at=at.add(v(0,lift,0));
  }
  if(d.ribbon()&&size>0){
   var prev=get(size-1);
   if(prev.at.sub(at).len()>3.2||!clear(p,prev.at,at))strip++;
  }
  double life=air&&d.foot()?(d.shape()==Trails.Shape.MOON?2:2.65):d.life()*.001;
  if(size==points.length)pop();
  points[(head+size++)%points.length]=new Knot(at,normal,dir,t,distance,pressure,radius,sequence++,strip,pose,air,wet,land,life);
  carry=0;when=t;
 }
 Knot nearby(V here,double radius,double t){
  for(int i=size-1;i>=0;i--){
   var k=get(i);
   V offset=k.at.sub(here);
   if(t-k.born>.25&&t-k.born<k.life-.22&&offset.len()<radius&&hypot(offset.x(),offset.z())>.91)return k;
  }
  return null;
 }
}

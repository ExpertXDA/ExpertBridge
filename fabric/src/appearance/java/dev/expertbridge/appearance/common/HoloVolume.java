package dev.expertbridge.appearance.common;

import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.common.Holograms.*;

public record HoloVolume(UUID world,double x,double y,double z,double yaw,double width,double height,double depth,boolean sphere){
 static final double EPS=1e-7;
 public HoloVolume{
  Objects.requireNonNull(world);
  if(!Double.isFinite(x+y+z+yaw+width+height+depth)||max(abs(x),max(abs(y),abs(z)))>30000000||abs(yaw)>360||min(width,min(height,depth))<=0||max(width,max(height,depth))>3)throw new IllegalArgumentException("Недопустимые координаты");
 }
 public static HoloVolume of(Kind k,UUID w,double x,double y,double z,double yaw){
  return new HoloVolume(w,x,y,z,yaw%360,k.radius,k.radius,k==Kind.IMPOSSIBLE_WINDOW?.75:k.radius,k!=Kind.IMPOSSIBLE_WINDOW);
 }
 public double extent(boolean alongX){return sphere?width:span(alongX?0:PI/2);}
 private double span(double angle){double a=angle-toRadians(yaw);return width*abs(cos(a))+depth*abs(sin(a));}
 private boolean separates(HoloVolume b,double a){return abs((b.x-x)*cos(a)+(b.z-z)*sin(a))>=span(a)+b.span(a)-EPS;}
 private static double sq(double v){return v*v;}
 public boolean intersects(HoloVolume b){
  if(!world.equals(b.world)||abs(y-b.y)>=height+b.height-EPS)return false;
  double dx=b.x-x,dz=b.z-z;
  if(sphere&&b.sphere)return sq(dx)+sq(dz)+sq(y-b.y)<sq(width+b.width-EPS);
  if(sphere)return b.intersects(this);
  double a=toRadians(yaw),c=toRadians(b.yaw);
  if(b.sphere)return sq(max(0,abs(dx*cos(a)+dz*sin(a))-width))+sq(max(0,abs(dz*cos(a)-dx*sin(a))-depth))+sq(max(0,abs(b.y-y)-height))<sq(b.width-EPS);
  return !separates(b,a)&&!separates(b,a+PI/2)&&!separates(b,c)&&!separates(b,c+PI/2);
 }
 public boolean block(int i,int j,int k){return intersects(new HoloVolume(world,i+.5,j+.5,k+.5,0,.5,.5,.5,false));}
 public double distance2(double a,double b,double c){return sq(x-a)+sq(y-b)+sq(z-c);}
 public static final class Index<T>{
  private record Cell(UUID world,int x,int z){}
  private final Map<Cell,Set<T>> buckets=new HashMap<>();
  private final Map<T,HoloVolume> records=new HashMap<>();
  private static void visit(UUID w,double x,double z,double dx,double dz,java.util.function.Consumer<Cell> action){
   for(int i=(int)floor((x-dx)/16);i<=floor((x+dx)/16);i++)
    for(int j=(int)floor((z-dz)/16);j<=floor((z+dz)/16);j++)action.accept(new Cell(w,i,j));
  }
  public void remove(T id){
   var p=records.remove(id);if(p==null)return;
   visit(p.world,p.x,p.z,p.extent(true),p.extent(false),key->{var set=buckets.get(key);set.remove(id);if(set.isEmpty())buckets.remove(key);});
  }
  public void put(T id,HoloVolume p){
   remove(id);records.put(id,p);
   visit(p.world,p.x,p.z,p.extent(true),p.extent(false),key->buckets.computeIfAbsent(key,k->new HashSet<>()).add(id));
  }
  public Set<T> near(UUID w,double x,double z,double r){
   var out=new HashSet<T>();visit(w,x,z,r,r,k->{var s=buckets.get(k);if(s!=null)out.addAll(s);});return out;
  }
  public T conflict(HoloVolume p,T ignore){
   for(T id:near(p.world,p.x,p.z,max(p.extent(true),p.extent(false))))if(!id.equals(ignore)&&p.intersects(records.get(id)))return id;
   return null;
  }
  public int size(){return records.size();}
  public int cells(){return buckets.size();}
 }
}

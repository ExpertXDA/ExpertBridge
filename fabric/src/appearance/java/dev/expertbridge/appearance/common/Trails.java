package dev.expertbridge.appearance.common;

import java.util.*;

public final class Trails {
 public static final String GROUP="trails";
 public static final long COOLDOWN=60000, RUN=8000, STOP=350;
 public enum Shape {ECHO,BLOOM,MOON,INK,COSMOS}
 public enum Mode {WALK,RUN,JUMP,GLIDE,STOP}
 public record Def(String key,String title,String description,String icon,Shape shape,List<Integer> palette,
                   int life,int count,int ground,int flight,int minimum,String finale,int duration){
  public Def{palette=List.copyOf(palette);if(palette.size()!=5||count<minimum||life<1000||duration<1)throw new IllegalArgumentException();}
  public String id(){return "trail."+key;}
  public boolean ribbon(){return shape==Shape.INK||shape==Shape.COSMOS;}
  public boolean foot(){return shape==Shape.BLOOM||shape==Shape.MOON;}
  public int limit(Preferences.Quality q){
   return switch(shape){case ECHO->q.count(2,4,6);case BLOOM->q.count(6,9,12);case MOON->q.count(6,10,14);default->q.count(64,112,count);};
  }
  public Catalog.Cosmetic item(){return new Catalog.Cosmetic(id(),GROUP,title,description,icon,"",9000+duration,palette.getFirst(),1,true,false);}
 }
 public static List<Def> ALL=List.of();
 public static Def get(String id){for(var d:ALL)if(d.id().equals(id))return d;return null;}
 public record Look(Preferences.Quality quality,int intensity,boolean dim,boolean echoes,boolean synergy,boolean finale){
  public Look{Objects.requireNonNull(quality);if(intensity<0||intensity>100)throw new IllegalArgumentException();}
  public static final Look DEFAULT=new Look(Preferences.Quality.HIGH,100,false,true,true,true);
 }
 // Only the distance and emission times are needed by the server. The client owns the actual geometry.
 public static final class Run {
  final Def def;
  final long[] times;
  final double[] distance;
  int head,size;
  long start=-1,last=-1,emitted=-1;
  double total,carry;
  boolean consumed;
  public Run(Def def){this.def=def;times=new long[def.count()];distance=new double[times.length];}
  public void clear(){head=size=0;total=carry=0;start=last=emitted=-1;consumed=false;}
  public int count(){return size;}
  public double length(){return size==0?0:total-distance[head];}
  public boolean enough(){return size>=def.minimum()&&(!def.ribbon()||length()>=3);}
  public boolean step(long now,double delta,boolean air,boolean blocked){
   if(delta>8||!Double.isFinite(delta)||delta<0){clear();return false;}
   total+=delta;
   while(size>0&&(now-times[head]>=def.life()||length()>(air?def.flight():def.ground()))){head=(head+1)%times.length;size--;}
   if(blocked){start=last=-1;carry=0;return false;}
   if(delta>.012){
    if(last<0||now-last>STOP){start=now;consumed=false;}
    last=now;carry+=delta;
    boolean emit=def.ribbon()||def.foot()&&!air&&carry>=.8||def.shape()==Shape.ECHO&&(emitted<0||now-emitted>=450);
    if(emit){
     if(size==times.length){head=(head+1)%times.length;size--;}
     int j=(head+size++)%times.length;times[j]=emitted=now;distance[j]=total;carry=0;
    }
   }else if(last>=0&&now-last>=STOP&&!consumed){
    consumed=true;
    return last-start>=RUN&&enough();
   }
   return false;
  }
 }
}

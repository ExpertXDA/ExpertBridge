package dev.expertbridge.appearance.common;

import java.util.*;

public final class Auras {
 public static final String GROUP="auras";
 public record Def(String key,String title,String description,String icon,List<Integer> palette,String intro,String outro,String scene,
                   int in,int out,int duration,int min,int max,double radius,double height,String geometry,String material){
  public Def{palette=List.copyOf(palette);if(min<duration||max<min||palette.isEmpty()||radius<=0||height<=0)throw new IllegalArgumentException();}
  public String id(){return "aura."+key;}
  public int previewMs(){return in+3500+duration+1000+out;}
  public Catalog.Cosmetic item(){return new Catalog.Cosmetic(id(),GROUP,title,description,icon,"",previewMs(),palette.getFirst(),1,true,false);}
  public long interval(long seed,int index){return new SplittableRandom(seed+0x9e3779b97f4a7c15L*index).nextLong(min,max+1L);}
 }
 public static List<Def> ALL=List.of();
 public static Def get(String id){for(var d:ALL)if(d.id().equals(id))return d;return null;}
 public record Look(Preferences.Quality quality,int intensity,boolean sound,boolean dim,boolean echoes,boolean synergy){
  public Look{Objects.requireNonNull(quality);if(intensity<0||intensity>100)throw new IllegalArgumentException("intensity");}
  public static final Look DEFAULT=new Look(Preferences.Quality.HIGH,100,true,false,true,true);
 }
 public static final class Schedule {
  private final Def def;private final long seed;
  private long next,start=-1;private int round;
  public Schedule(Def def,long seed,long now){this.def=def;this.seed=seed;next=now+def.interval(seed,round++);}
  public long start(){return start;}
  public long next(){return next;}
  public void update(long now,boolean eligible,boolean force){
   if(start>=0){
    if(!eligible||now-start>=def.duration){start=-1;next=now+def.interval(seed,round++);}
   }else if(eligible&&(force||now>=next))start=now;
   else if(now>=next)next=now+2500;
  }
 }
}

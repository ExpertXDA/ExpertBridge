package dev.expertbridge.appearance.common;

import java.util.*;

public final class Holograms {
 public static final String GROUP="holograms";
 public enum Kind {
  POCKET_UNIVERSE, VOID_HEART, CLOUD_GARDEN, IMPOSSIBLE_WINDOW, CHRONOSPHERE;
  public double radius;
  public List<String> partners,modes;
  private int version;
  private final int[] seconds = new int[3];
  Kind(){clear();}
  public void clear(){
   radius=1;version=1;partners=List.of("");modes=List.of("");Arrays.fill(seconds,1);
  }
  public void configure(double radius,int version,List<String> partners,List<String> modes,List<Integer> eventMs){
   this.radius=radius;this.version=version;this.partners=List.copyOf(partners);this.modes=List.copyOf(modes);
   for(int i=0;i<3;i++)seconds[i]=eventMs.get(i)/1000;
  }
  public String id(){return "hologram."+name().toLowerCase(Locale.ROOT);}
  public int duration(int i){return seconds[i];}
  public String size(){return this==IMPOSSIBLE_WINDOW?"3 × 3 × 1,5":"Ø "+(int)(radius*2);}
 }
 public static Kind get(String id){for(var k:Kind.values())if(k.id().equals(id))return k;return null;}
 public record Look(Preferences.Quality quality,int range,int glow,boolean own,boolean others,boolean reduced,boolean events,boolean pairs,boolean sound){
  public static final Look DEFAULT=new Look(Preferences.Quality.HIGH,48,85,true,true,false,true,true,true);
  public Look{if(range<8||range>96||glow<0||glow>100)throw new IllegalArgumentException("Display range");}
  public int flags(){return (own?1:0)|(others?2:0)|(reduced?4:0)|(events?8:0)|(pairs?16:0)|(sound?32:0);}
  public static Look of(int q,int r,int g,int f){return new Look(Preferences.Quality.values()[q],r,g,(f&1)!=0,(f&2)!=0,(f&4)!=0,(f&8)!=0,(f&16)!=0,(f&32)!=0);}
 }
 public record Phase(int event,double elapsed,double clock){}
 // A repeating table with prefix integrals skips arbitrarily long offline periods in constant space.
 public static final class Schedule {
  private final Kind kind;
  private final int[] start=new int[24],event=new int[24];
  private final double[] drift=new double[25];
  private final int period;
  public Schedule(Kind k,long seed){
   kind=k;var rng=new Random(seed^k.version);int t=0;
   for(int i=0;i<24;i++){
    int e=rng.nextInt(3);
    int wait=60+rng.nextInt(61);
    if(k==Kind.CLOUD_GARDEN&&e==2&&((t+wait)%120<75||(t+wait)%120>110))e=rng.nextInt(2);
    if(k==Kind.CLOUD_GARDEN&&i>=22){
     // Close the table at a multiple of the independent 120 second solar period.
     e=i-22;
     if(i==22){int total=120+Math.floorMod(-t-20,120);wait=total/2;}
     else wait=60+Math.floorMod(-t-12-60,120);
    }
    start[i]=t+wait;event[i]=e;t=start[i]+k.duration(e);
    drift[i+1]=drift[i]+(k==Kind.CHRONOSPHERE?shift(e,k.duration(e)):0);
   }
   period=t;
  }
  public Phase at(double seconds){
   double time=Math.max(0,seconds),cycles=Math.floor(time/period),pos=time-cycles*period;
   int i=Arrays.binarySearch(start,(int)pos);if(i<0)i=-i-2;
   if(i<0)return new Phase(-1,0,time+cycles*drift[24]);
   int e=event[i];double age=pos-start[i];
   return new Phase(age<kind.duration(e)?e:-1,age,time+cycles*drift[24]+drift[i]+(kind==Kind.CHRONOSPHERE?shift(e,age):0));
  }
 }
 // Integral of smoothstep velocity from zero to one.
 private static double ramp(double t,double length){double x=Math.clamp(t/length,0,1);return length*x*x*x*(1-.5*x)+Math.max(0,t-length);}
 public static double shift(int e,double t){
  return -ramp(t,2)+switch(e){
   case 0->ramp(t-5,2);
   case 1->-ramp(t-3,1)+2*ramp(t-9,2);
   default->ramp(t-14,1);
  };
 }
}

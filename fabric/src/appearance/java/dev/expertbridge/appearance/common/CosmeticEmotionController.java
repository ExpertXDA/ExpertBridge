package dev.expertbridge.appearance.common;

import static dev.expertbridge.appearance.common.Accessories.*;

public final class CosmeticEmotionController {
 public record Reaction(Mood mood,long start,int duration,boolean manual,long revision){
  public boolean active(long now){return now>=start&&now-start<duration;}
 }
 private long revision,again,automatic;
 private Reaction current;
 public Reaction at(long now){return current!=null&&current.active(now)?current:null;}
 public long remaining(long now){return Math.max(0,again-now);}
 public void clear(){current=null;}
 public boolean offer(Mood mood,int ms,boolean manual,long now){
  if(ms<1||ms>5000||mood==null)throw new IllegalArgumentException();
  if(manual){
   if(now<again)return false;
   again=now+3000;
  }else{
   var active=at(now);
   if(active!=null){
    if(active.manual||active.mood==mood)return false;
    boolean hit=mood==Mood.ANGER||mood==Mood.FEAR;
    if(!hit&&(active.mood==Mood.ANGER||active.mood==Mood.FEAR))return false;
   }
   if(now<automatic&&mood!=Mood.ANGER&&mood!=Mood.FEAR)return false;
   automatic=now+500;
  }
  current=new Reaction(mood,now,ms,manual,++revision);return true;
 }
}

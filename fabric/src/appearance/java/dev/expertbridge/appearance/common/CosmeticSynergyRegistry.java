package dev.expertbridge.appearance.common;

import java.util.*;

public final class CosmeticSynergyRegistry {
 public enum Priority {IDLE,DECORATION,BACKGROUND,CATCH_UP,USER,TRANSITION,SECRET,CRITICAL,CLEAR}
 public record Rule(String id,Set<String> required,List<String> clips,int period,int duration,Priority priority,Preferences.Quality minimum){
  public Rule{required=Set.copyOf(required);clips=List.copyOf(clips);if(required.size()<2||clips.isEmpty()||period<duration||duration<1)throw new IllegalArgumentException();}
  public boolean allows(Priority current,Preferences.Quality quality){return priority.compareTo(current)>=0&&quality.compareTo(minimum)>=0;}
  public String clip(long seed,long elapsed){
   if(elapsed<0||elapsed%period>=duration)return "";
   return clips.get(Math.floorMod(seed+elapsed/period,clips.size()));
  }
 }
 private final Map<String,Rule> rules=new LinkedHashMap<>();
 public void register(Rule r){if(rules.putIfAbsent(r.id,r)!=null)throw new IllegalArgumentException("duplicate synergy");}
 public Rule select(Set<String> equipped){
  Rule best=null;
  for(var r:rules.values())if(equipped.containsAll(r.required)&&(best==null||r.priority.compareTo(best.priority)>0))best=r;
  return best;
 }
 public int count(){return rules.size();}
 public Rule get(String id){return rules.get(id);}
 public Rule interaction(String first,String second){
  if(first==null||second==null||first.equals(second)||second.isBlank())return null;
  return select(Set.of(first,second));
 }
 public static CosmeticSynergyRegistry DEFAULT=new CosmeticSynergyRegistry();
}

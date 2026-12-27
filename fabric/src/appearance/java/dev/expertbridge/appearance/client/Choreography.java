package dev.expertbridge.appearance.client;

import com.google.gson.*;
import java.io.*;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import dev.expertbridge.appearance.client.Geometry.V;

/** Primary body motion authored as shared Blockbench tracks. Angles are local degrees. */
final class Choreography {
 record Key(double time,V value){}
 record Sample(Map<String,V> tracks) {
  V get(String name){return tracks.getOrDefault(name,ZERO);}
  Sample height(double amount){var copy=new HashMap<>(tracks);V p=get("root_position");copy.put("root_position",v(p.x(),p.y()*amount,p.z()));return new Sample(Map.copyOf(copy));}
  Sample heldArms(int mask,double weight){
   if(mask==0||weight<=0)return this;
   var copy=new HashMap<>(tracks);
   for(int i=0;i<2;i++)if((mask&(1<<i))!=0){
    String arm=i==0?"upper_arm_r":"upper_arm_l";
    V r=get(arm);copy.put(arm,r.lerp(v(-18,0,0),weight));
   }
   return new Sample(Map.copyOf(copy));
  }
  Sample clearance(double amount){var copy=new HashMap<>(tracks);V p=get("root_position");copy.put("root_position",v(p.x(),p.y()>0?p.y()*amount:p.y(),p.z()));return new Sample(Map.copyOf(copy));}
 }
 private static Map<String,Map<String,List<Key>>> CLIPS=Map.of();
 private static Map<String,List<Key>> SECONDARY=Map.of();
 static void reload(){CLIPS=load();SECONDARY=secondary();}
 static void clear(){CLIPS=Map.of();SECONDARY=Map.of();}
 static Sample sample(String id,double time){
  var tracks=CLIPS.get(id);if(tracks==null)throw new IllegalArgumentException("Missing authored clip "+id);
  var out=new HashMap<String,V>();tracks.forEach((name,keys)->out.put(name,evaluate(keys,time)));
  return new Sample(Map.copyOf(out));
 }
 private static V evaluate(List<Key> keys,double time){
  if(keys.isEmpty())return ZERO;
  if(time<=keys.getFirst().time())return keys.getFirst().value();
  for(int i=1;i<keys.size();i++){Key a=keys.get(i-1),b=keys.get(i);if(time<=b.time())return a.value().lerp(b.value(),smooth(a.time(),b.time(),time));}
  return keys.getLast().value();
 }
 static double secondary(int index,double time){
  List<Key> keys=SECONDARY.get("tendril_"+index);
  return keys==null?0:Math.toRadians(evaluate(keys,time).z());
 }
 private static Map<String,Map<String,List<Key>>> load(){
  try(var in=AppearanceLibrary.open("choreography.json")){
   if(in==null)throw new IllegalStateException("Authored choreography missing");
   var clips=JsonParser.parseReader(new InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("clips");
   var out=new HashMap<String,Map<String,List<Key>>>();
   for(var clip:clips.entrySet()){
    var channels=new HashMap<String,List<Key>>();
    for(var track:clip.getValue().getAsJsonObject().getAsJsonObject("tracks").entrySet()){
     var keys=new ArrayList<Key>();
     for(var e:track.getValue().getAsJsonArray()){var a=e.getAsJsonArray();keys.add(new Key(a.get(0).getAsDouble(),v(a.get(1).getAsDouble(),a.get(2).getAsDouble(),a.get(3).getAsDouble())));}
     channels.put(track.getKey(),List.copyOf(keys));
    }out.put(clip.getKey(),Map.copyOf(channels));
   }return Map.copyOf(out);
  }catch(IOException e){throw new UncheckedIOException(e);}
 }
 private static Map<String,List<Key>> secondary(){
  try(var in=AppearanceLibrary.open("void-secondary.motion.json")){
   if(in==null)return Map.of();var out=new HashMap<String,List<Key>>();
   for(var e:JsonParser.parseReader(new InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("keyframes")){
    var a=e.getAsJsonObject();var q=a.getAsJsonArray("value");
    out.computeIfAbsent(a.get("bone").getAsString(),k->new ArrayList<>()).add(new Key(a.get("time").getAsDouble(),v(q.get(0).getAsDouble(),q.get(1).getAsDouble(),q.get(2).getAsDouble())));
   }return out;
  }catch(IOException e){throw new UncheckedIOException(e);}
 }
}
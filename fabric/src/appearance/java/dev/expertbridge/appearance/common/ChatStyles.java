package dev.expertbridge.appearance.common;

import java.util.*;

public final class ChatStyles {
 private ChatStyles(){}
 public static final List<String> SLOTS=List.of("prefix","suffix","style");
 public static final List<String> FORMATS=List.of("format.bold","format.italic");
 public record Entry(String id,String slot,String name,String description,String text,List<Integer> palette) {
  public Entry {
   if(!(SLOTS.contains(slot)&&id.startsWith(slot+".")||FORMATS.contains(id)&&slot.equals(id))||!id.matches("[a-z]+[.][a-z_]+")||palette.isEmpty())throw new IllegalArgumentException(id);
   palette=List.copyOf(palette);
  }
 }
 public static List<Entry> ALL=List.of();
 public static Entry find(String id){for(var e:ALL)if(e.id.equals(id))return e;return null;}
 public static List<Entry> all(String slot){return ALL.stream().filter(e->e.slot().equals(slot)).toList();}
 public static int color(Entry e,int index,int total){
  return color(e.palette(),index,total);
 }
 public static int color(List<Integer> palette,int index,int total){
  if(palette.size()==1||total<=1)return palette.getFirst();
  double x=Math.clamp(index/(double)(total-1),0,1)*(palette.size()-1);
  int i=Math.min((int)x,palette.size()-2);
  int a=palette.get(i),b=palette.get(i+1),rgb=0;
  for(int shift=0;shift<24;shift+=8){
   int start=(a>>shift)&255,end=(b>>shift)&255;
   rgb|=(int)Math.round(start+(end-start)*(x-i))<<shift;
  }
  return rgb;
 }
}

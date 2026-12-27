package dev.expertbridge.appearance.common;

import java.util.*;

/** Server-authoritative tokens shared with the wardrobe preview. No MiniMessage input. */
public final class IdentityCatalog {
 private IdentityCatalog(){}
 public record Title(String id,String name,String description,int number,int level,String symbol,List<Integer> palette){
  public String display(){return symbol+" "+name+" "+symbol;}
  public String requirement(){return id;}
  public Set<String> contexts(){return Set.of("chat","tab");}
 }
 public static List<Title> TITLES=List.of();
 public static Title title(String id){
  if(id!=null)for(var t:TITLES)if(t.id().equals(id))return t;
  return null;
 }
 public static List<String> RANK=List.of();
 public static List<String> RANK_ID=List.of();
 public static List<Integer> COLORS=List.of();
 public static List<String> COLOR_NAMES=List.of();
 public static List<List<Integer>> THEMES=List.of();
 public static List<String> THEME_NAMES=List.of();
 public static List<String> FRAMES=List.of();
 public static int frameLevel(int index){return switch(index){case 0->0;case 1->1;case 2->2;case 3,4->3;case 5->4;default->throw new IllegalArgumentException("Неизвестный знак");};}
 public static String frame(String text,int index){
  if(index==0||text.isBlank())return text;
  String mark=FRAMES.get(index);
  return mark+" "+text+" "+(index==4?"· ✧":mark);
 }
 public static String hex(int rgb){return HexFormat.of().toHexDigits(rgb,6);}
 // Require legibility over a dark Minecraft chat backdrop, including midpoints.
 private static boolean legible(int rgb){
  int r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
  return r*2126+g*7152+b*722>=1200000;
 }
 public record Scheme(List<Integer> colors,int frame){
  public static final Scheme DEFAULT=new Scheme(List.of(),0);
  public Scheme {
   colors=List.copyOf(colors);
   if(colors.size()>5||colors.stream().anyMatch(i->i<0||i>0xffffff||!legible(i)))
    throw new IllegalArgumentException("Допустимо до 5 светлых оттенков");
   frameLevel(frame);
  }
  public int required(){
   int rank=switch(colors.size()){case 0->0;case 1->1;case 2->2;case 3->3;default->4;};
   for(int color:colors){
    int i=COLORS.indexOf(color);
    rank=Math.max(rank,i<0?4:i<4?1:i<8?2:3);
   }
   return Math.max(rank,frameLevel(frame));
  }
  public String palette(){return String.join(".",colors.stream().map(IdentityCatalog::hex).toList());}
  public String code(){return (colors.isEmpty()?"auto":palette())+"/"+frame;}
  public static Scheme parse(String code){
   if(code==null||code.isEmpty())return DEFAULT;
   if(code.length()>36||!code.matches("(?:auto|[0-9a-fA-F]{6}(?:[.][0-9a-fA-F]{6}){0,4})/[0-5]"))
    throw new IllegalArgumentException("Ожидается палитра HEX или автовыбор");
   String[] parts=code.split("/");
   return new Scheme(parts[0].equals("auto")?List.of():Arrays.stream(parts[0].split("[.]")).map(s->Integer.parseInt(s,16)).toList(),Integer.parseInt(parts[1]));
  }
  public static Scheme safe(String code){
   try{return parse(code);}catch(IllegalArgumentException ex){return DEFAULT;}
  }
  public Scheme color(int index,int rgb){
   var next=new ArrayList<>(colors);
   if(index==0&&next.isEmpty())next.add(rgb);
   else if(index>=0&&index<next.size())next.set(index,rgb);
   else throw new IllegalArgumentException("Сначала выбери точку");
   return new Scheme(next,frame);
  }
 }
}

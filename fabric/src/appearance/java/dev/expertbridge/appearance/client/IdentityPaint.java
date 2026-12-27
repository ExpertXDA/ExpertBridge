package dev.expertbridge.appearance.client;

import dev.expertbridge.api.UiDocument;
import dev.expertbridge.appearance.common.ChatStyles;
import dev.expertbridge.appearance.common.IdentityCatalog;
import java.util.*;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import static dev.expertbridge.appearance.common.IdentityCatalog.*;

final class IdentityPaint {
 private static final int PAPER=0xffeff6ff,MUTED=0xffa0b1c7,ICE=0xff79e6fa,MINT=0xff80ebc1,BASE=0xff202b3c;
 private static final Pattern LETTER=Pattern.compile("\\X");
 private final Font font=Minecraft.getInstance().font;
 private Map<String,UiDocument.Node> document;
 private Component title,name,line,tabLine;
 private List<net.minecraft.util.FormattedCharSequence> wrapped;
 private final Map<String,List<Integer>> samples=new HashMap<>();
 private final Map<String,Component> captions=new HashMap<>();
 private static void box(GuiGraphics g,int x,int y,int w,int h,int color){g.fill(x,y,x+w,y+h,color);}
 private void label(GuiGraphics g,String text,int x,int y,int c){g.drawString(font,text,x,y,c,false);}
 private void center(GuiGraphics g,Component text,int x,int y,int color){
  g.drawString(font,text,x-font.width(text)/2,y-4,color,false);
 }
 private static void outline(GuiGraphics g,int x,int y,int w,int h,int color){
  box(g,x,y,w,1,color);box(g,x,y+h-1,w,1,color);box(g,x,y,1,h,color);box(g,x+w-1,y,1,h,color);
 }
 private static void stripe(GuiGraphics g,int x,int y,int width,int h,List<Integer> stops){
  if(stops.isEmpty())return;
  int count=stops.size()==1?1:Math.min(width,36);
  for(int i=0;i<count;i++){
   int l=i*width/count,r=(i+1)*width/count;
   box(g,x+l,y,r-l,h,0xff000000|ChatStyles.color(stops,i,count));
  }
 }
 private static List<Integer> palette(String value){
  if(!value.matches("[0-9a-f]{6}(?:[.][0-9a-f]{6}){0,6}"))return List.of();
  return Arrays.stream(value.split("[.]")).map(hex->Integer.parseInt(hex,16)).toList();
 }
 private Component painted(String text,List<Integer> stops){
  if(stops.isEmpty())return Component.literal(text);
  var out=Component.empty();var glyphs=LETTER.matcher(text).results().map(r->r.group()).toList();
  for(int i=0;i<glyphs.size();i++)out.append(Component.literal(glyphs.get(i)).withColor(ChatStyles.color(stops,i,glyphs.size())));
  return out;
 }
 private Component sample(String key){
  var n=document.get("id-preview-"+key);
  if(n==null||n.action()==null)return Component.empty();
  String[] scheme=n.action().value().split("/");
  if(scheme.length!=3)return Component.literal(n.text());
  List<Integer> colors=palette(scheme[1]);
  String text=n.text();
  if(font.width(text)>476||scheme[2].startsWith("b")&&font.width(text)>394)
   text=font.plainSubstrByWidth(text,scheme[2].startsWith("b")?350:458)+"…";
  var out=painted(text,colors).copy();
  if(scheme[2].startsWith("b"))out.withStyle(ChatFormatting.BOLD);
  if(scheme[2].endsWith("i"))out.withStyle(ChatFormatting.ITALIC);
  return out;
 }
 private void rebuild(Map<String,UiDocument.Node> nodes){
  document=nodes;captions.clear();samples.clear();
  title=sample("title");line=sample("text");
  var row=Component.empty();
  var before=sample("prefix");var after=sample("suffix");
  if(font.width(before)>0)row.append(before).append(" ");
  row.append(sample("lp-left")).append(sample("name")).append(sample("lp-right"));
  if(font.width(after)>0)row.append(" ").append(after);
  name=row;wrapped=font.split(name,478);
  tabLine=font.width(title)==0?name:Component.empty().append(title).append(" ").append(name);
  for(var node:nodes.values()){
   String k=node.key();
   if(k.startsWith("id-title-")){
    var t=TITLES.get(Integer.parseInt(k.substring(9))-1);
    captions.put(k,painted(t.name(),t.palette()));continue;
   }
   if(k.startsWith("id-fav-")||k.startsWith("id-point-"))samples.put(k,palette(node.text()));
  }
 }
 boolean surface(GuiGraphics g,Map<String,UiDocument.Node> nodes,int x,int y){
  if(!nodes.containsKey("id-preview-name")){document=null;return false;}
  if(nodes!=document)rebuild(nodes);
  boolean editor=nodes.containsKey("id-preview-text"),isTab=!editor&&!nodes.containsKey("id-title-1")&&!nodes.containsKey("id-field");
  int height=editor?47:35;
  g.fillGradient(x+151,y+30,x+652,y+30+height,0xff142237,0xff101825);
  box(g,x+151,y+30,2,height,0xff558aa0);
  int mid=x+401;
  if(isTab&&font.width(name)<=406&&font.width(title)<=406){
   label(g,"TAB",x+164,y+43,MUTED);
   for(int i=0;i<5;i++)box(g,x+619+4*i,y+52-2*i,3,3+2*i,MINT);
  }
  if(isTab&&font.width(tabLine)<=406)center(g,tabLine,mid,y+48,PAPER);
  else if(wrapped.size()>1){
   if(font.width(title)>0)center(g,title,mid,y+37,0xffe6d6ff);
   for(int i=0;i<2;i++){
    var row=wrapped.get(i);
    g.drawString(font,row,mid-font.width(row)/2,y+(font.width(title)>0?43:38)+i*10,PAPER,false);
   }
  }else{
   if(font.width(title)>0)center(g,title,mid,y+40,0xffe6d6ff);
   center(g,name,mid,y+(font.width(title)>0?55:48),PAPER);
  }
  if(editor)center(g,line,mid,y+68,PAPER);
  return true;
 }
 boolean paint(GuiGraphics g,AbstractWidget w,UiDocument.Node n,boolean hot,boolean focus){
  String key=n.key();
  if(key.startsWith("id-preview-"))return true;
  if(n.kind()!=UiDocument.Kind.BUTTON)return false;
  boolean sel=n.control() instanceof UiDocument.ButtonState b&&b.selected();
  int x=w.getX(),y=w.getY(),a=w.getWidth(),h=w.getHeight(),cx=x+a/2,cy=y+h/2;
  String s=n.text();
  int ink=w.active?sel||hot?ICE:PAPER:MUTED;
  boolean primary=(key.equals("id-apply")||key.equals("id-submit"))&&w.active;
  boolean donate=key.equals("id-donate");
  box(g,x,y,a,h,primary?hot?0xff94efdc:0xff68d8bb:donate?hot?0xff55446c:0xff3d3451:hot?0xff344960:sel?0xff244357:!w.active?0xff1a2331:BASE);
  if(key.startsWith("id-title-")){
   var t=TITLES.get(Integer.parseInt(key.substring(9))-1);
   int color=0xff000000|t.palette().getFirst();
   box(g,x+5,y+4,18,18,0xff152030);
   center(g,Component.literal(t.symbol()),x+14,cy,color);
   var caption=captions.get(key);
   if(caption!=null)g.drawString(font,caption,x+29,cy-4,PAPER,false);
   String rank=RANK.get(t.level());
   label(g,rank,x+a-21-font.width(rank),cy-4,MUTED);
   if(s.endsWith("×")){
    box(g,x+a-14,cy-1,8,6,MUTED);outline(g,x+a-13,cy-5,6,6,MUTED);box(g,x+a-11,cy+1,2,2,BASE);
   }else if(s.endsWith("✓"))label(g,"✓",x+a-15,cy-4,MINT);
   if(sel)box(g,x,y,2,h,color);
  }else if(key.startsWith("id-palette-")){
   int idx=Integer.parseInt(key.substring(11));
   int fill=COLORS.get(idx)|0xff000000;
   box(g,x+3,y+3,a-6,h-6,fill);
   if(sel)center(g,Component.literal("✓"),cx,cy,0xff102433);
   else if(s.endsWith("×")){
    outline(g,cx-3,cy-5,6,6,0xff233a50);box(g,cx-4,cy-1,8,6,0xff233a50);box(g,cx-1,cy,2,3,fill);
   }
  }else if(key.startsWith("id-theme-")){
   int idx=Integer.parseInt(key.substring(9));
   stripe(g,x+6,y+h-5,a-12,3,THEMES.get(idx));
   center(g,Component.literal(s),cx,cy-2,ink);
  }else if(key.startsWith("id-point-")||key.startsWith("id-fav-")){
   var colors=samples.getOrDefault(key,List.of());
   if(colors.isEmpty())center(g,Component.literal(s),cx,cy,MUTED);
   else stripe(g,x+5,y+5,a-10,h-10,colors);
  }else center(g,Component.literal(font.plainSubstrByWidth(s,a-5)),cx,cy,primary?0xff112738:donate?0xffe8caff:ink);
  if(sel||focus||hot)outline(g,x,y,a,h,focus?0xffffd78c:sel?ICE:0xff689cb5);
  return true;
 }
}

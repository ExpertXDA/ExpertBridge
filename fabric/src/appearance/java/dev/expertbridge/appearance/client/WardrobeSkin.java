package dev.expertbridge.appearance.client;

import dev.expertbridge.api.UiDocument;
import dev.expertbridge.appearance.common.Catalog;
import dev.expertbridge.appearance.common.ChatStyles;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Only paints widgets owned by the wardrobe. Bridge retains layout, focus, clipping and input. */
public final class WardrobeSkin {
 private final Map<AbstractWidget,String> keys=new IdentityHashMap<>();
 private Map<String,UiDocument.Node> nodes;
 private final Map<String,Float> highlights=new HashMap<>();
 private final Map<String,Float> toggles=new HashMap<>();
 private long previous; private float blend;
 private String hintKey;
 private final IdentityPaint identity=new IdentityPaint();
 private ChatSample chat;
 private final Font font=Minecraft.getInstance().font;

 private static final int PAPER=0xffeff6ff,MUTED=0xffa0b1c7,ICE=0xff79e6fa,MINT=0xff80ebc1;
 private static void box(GuiGraphics g,int x,int y,int w,int h,int color){g.fill(x,y,x+w,y+h,color);}
 private void label(GuiGraphics g,String s,int x,int y,int c){g.drawString(font,s,x,y,c,false);}
 private void center(GuiGraphics g,String s,int x,int y,int c){label(g,s,x-font.width(s)/2,y-4,c);}
 private static boolean chosen(UiDocument.Node n){return n.control() instanceof UiDocument.ButtonState b&&b.selected();}
 private static String time(Catalog.Cosmetic c){return (c.durationMs()%1000==0?""+c.durationMs()/1000:""+c.durationMs()/1000d).replace('.',',')+" с";}
 private static void glyph(GuiGraphics g,int x,int y,String key,int c){glyph(g,x,y,key,c,1);}
 private static void glyph(GuiGraphics g,int x,int y,String key,int c,int scale){
  int[] rows=switch(key){
   case "cat.death"->new int[]{124,254,511,403,403,511,254,84,84};
   case "cat.join"->new int[]{62,34,162,98,482,98,162,34,62};
   case "cat.familiars"->new int[]{0,68,238,68,273,313,125,254,198};
   case "cat.accessories"->new int[]{0,124,170,325,511,146,84,56,16};
   case "cat.auras"->new int[]{16,56,84,146,313,146,84,56,16};
   case "cat.trails"->new int[]{0,2,7,50,123,48,396,12,0};
   case "cat.holograms"->new int[]{16,56,108,198,387,511,16,56,124};
   case "cat.skins"->new int[]{198,365,313,455,68,68,68,68,124};
   case "cat.personalize","cat.titles"->new int[]{16,273,443,341,273,254,0,254,0};
   case "cat.personal"->new int[]{56,68,68,56,0,124,130,257,257};
   case "cat.inscription"->new int[]{0,511,257,381,257,313,257,511,0};
   case "cat.tab"->new int[]{511,257,511,257,365,257,365,257,511};
   case "cat.preset"->new int[]{16,108,387,108,16,387,108,387,124};
   case "cat.editor"->new int[]{124,130,293,257,329,257,241,10,12};
   case "cat.donate"->new int[]{124,130,313,273,257,130,68,40,16};
   case "cat.back"->new int[]{0,8,4,2,511,2,4,8,0};
   case "cat.chat"->new int[]{254,257,257,341,257,257,502,12,4};
   case "chat-prefix"->new int[]{0,7,1,497,1,241,1,7,0};
   case "chat-suffix"->new int[]{0,448,256,287,256,271,256,448,0};
   case "chat-style"->new int[]{0,511,273,16,16,16,16,56,0};
   case "chat-on"->new int[]{0,0,256,384,193,99,54,28,8};
   case "settings"->new int[]{56,186,511,238,455,238,511,186,56};
   case "preview"->new int[]{128,192,240,252,254,252,240,192,128};
   case "pause"->new int[]{0,198,198,198,198,198,198,198,0};
   case "stop"->new int[]{0,254,254,254,254,254,254,254,0};
   case "restart"->new int[]{124,386,449,480,1,1,130,68,56};
   case "view-reset"->new int[]{56,68,511,273,297,297,273,257,511};
   case "variant"->new int[]{511,257,325,257,273,257,325,257,511};
   case "sound"->new int[]{8,25,58,249,249,249,58,25,8};
   case "mute"->new int[]{16,48,117,498,501,496,112,48,16};
   case "locked"->new int[]{56,68,68,254,254,238,238,254,254};
   case "$close"->new int[]{0,198,108,56,16,56,108,198,0};
   default->new int[]{16,16,56,124,511,124,56,16,16};
  };
  for(int i=0;i<rows.length;i++)for(int j=0;j<9;j++)if((rows[i]&(256>>j))!=0)box(g,x+(j-4)*scale,y+(i-4)*scale,scale,scale,c);
 }
 public void surface(GuiGraphics g,Map<String,UiDocument.Node> nodes,Map<String,AbstractWidget> controls,int sx,int sy,int width,int height){
  long now=System.nanoTime();
  blend=Math.clamp((now-previous)/90_000_000f,0f,1f);previous=now;
  if(nodes.get("wardrobe").control() instanceof dev.expertbridge.api.UiPresentation style&&style.reducedMotion())blend=1;
  if(!nodes.containsKey("quality-heading")&&!nodes.containsKey("chat-apply"))toggles.clear();
  if(this.nodes!=nodes)chat=nodes.containsKey("chat-apply")?new ChatSample(nodes):null;
  this.nodes=nodes;keys.clear();controls.forEach((k,w)->keys.put(w,k));
  int x=sx+5,y=sy+23;
  box(g,sx-2,sy-2,width+4,height+5,0xff0a0e17);
  box(g,sx,sy,width,height,0xff151b27);
  box(g,sx,sy,width,22,0xff273143);
  box(g,sx,sy,width,1,0xff39465a);
  glyph(g,x+10,y-12,"brand",ICE);
  label(g,"Гардероб",x+22,y-16,PAPER);
  if(hintKey!=null){
   var target=nodes.get(hintKey);
   if(target!=null){
    String hint=switch(hintKey){
     case "preview-sound"->target.control() instanceof UiDocument.Toggle sound&&sound.checked()?"Выключить звук":"Включить звук";
     case "seek"->"Перемотка с паузой";
     case "view-reset"->"Сбросить ракурс и масштаб";
     default->target.text();
    };
    label(g,hint,x+width-39-font.width(hint),y-16,ICE);
   }
   hintKey=null;
  }
  box(g,sx,y-1,145,height-22,0xff101521);
  label(g,nodes.containsKey("cat.back")?"МОЙ СТИЛЬ":"КАТЕГОРИИ",x+12,y+4,MUTED);
  box(g,x+10,y+(nodes.containsKey("cat.back")?42:193),113,1,0xff293448);
  box(g,x+10,y+267,113,1,0xff293448);
  if(identity.surface(g,nodes,x,y)||InscriptionWorld.panel(g,nodes,x,y)||PresetPreview.surface(g,nodes,x,y,font))return;
  if(chat!=null){
   box(g,x+151,y+55,501,56,0xff0d1421);
   box(g,x+151,y+55,2,56,0xff417387);
   label(g,"Пример сообщения",x+164,y+65,MUTED);
   if(!nodes.containsKey("chat-offline"))label(g,chat.count,x+639-font.width(chat.count),y+65,ICE);
   int step=chat.lines.size()>2?10:14;
   int first=87-(chat.lines.size()-1)*step/2;
   for(int i=0;i<chat.lines.size();i++)g.drawString(font,chat.lines.get(i),x+164,y+first+i*step,PAPER,false);
   box(g,x+151,y+221,501,31,0xff202938);
   return;
  }
  if(nodes.containsKey("slot-0")||nodes.containsKey("choose-sword")||nodes.containsKey("batch-tools")){box(g,x+358,y+16,297,284,0xff202938);return;}
  if(nodes.containsKey("quality-heading")){
   label(g,"Настройки",x+160,y+5,ICE);
   box(g,x+155,y+20,245,166,0xff202938);
   box(g,x+416,y+20,236,166,0xff202938);
   box(g,x+155,y+195,497,91,0xff202938);
   return;
  }
  if(nodes.containsKey("empty-title")){
   String category=nodes.values().stream().filter(n->n.key().startsWith("cat.")&&chosen(n))
     .map(UiDocument.Node::key).findFirst().orElse("brand");
   glyph(g,x+401,y+118,category,0xff264865,3);
   glyph(g,x+401,y+116,category,ICE,3);
   glyph(g,x+379,y+109,"brand",0xffa4bcfc);
   glyph(g,x+426,y+124,"brand",0xffa4bcfc);
   return;
  }
  box(g,x+357,y-1,width-362,height-22,0xff1d2534);
  for(var n:nodes.values())if(n.key().startsWith("item.")&&chosen(n)){
   var c=Catalog.current().find(n.key().substring(5)).orElse(null);if(c==null)continue;
   label(g,Catalog.current().category(c.category()).orElseThrow().name(),x+151,y+4,MUTED);
   if(c.category().equals("skins")&&nodes.get("skin-types")!=null&&nodes.containsKey("seek")){
    String title=nodes.get("skin-types").text();
    for(var t:dev.expertbridge.appearance.common.EquipmentSkins.TYPES)if(title.equals(t.label+" ›")){
     String name=dev.expertbridge.appearance.common.EquipmentSkins.theme(c.id()).title(t);
     label(g,font.plainSubstrByWidth(name,192),x+369,y+4,PAPER);
    }
   }else label(g,c.name(),x+369,y+4,PAPER);
   if(!nodes.containsKey("seek"))return;
   var seek=nodes.get("seek");
   var slider=controls.get("seek");
   double progress=slider!=null&&seek!=null&&seek.control() instanceof UiDocument.Numeric range?
     position(slider,range,true):Scenes.playback();
   String timecode=clock(c.durationMs(),progress);
   label(g,timecode,x+650-font.width(timecode),y+4,ICE);
  }
  g.fillGradient(x+366,y+18,x+654,y+199,0xff101827,0xff314562);
  for(int i=0;i<33;i++)box(g,x+372+i*79%274,y+25+i*47%134,1,1,0x728dc6f1);
  for(int i=0;i<5;i++)box(g,x+437+i*7,y+164+i*3,146-i*14,3,0x64131c2e);
 }
 static String clock(int millis,double progress){
  int value=(int)Math.round(Math.clamp(progress,0,1)*millis/100d);
  int total=millis/100;
  return value/10+","+value%10+" / "+total/10+","+total%10+" с";
 }
 // Keep glyph styling tied to the same catalogue interpolation as the server.
 // Build components only when Bridge replaces the document, not on every frame.
 private static final class ChatSample {
  final Map<String,ChatStyles.Entry> entries=new HashMap<>();
  final Map<String,Component> labels=new HashMap<>();
  final List<net.minecraft.util.FormattedCharSequence> lines;
  final String count;
  final boolean custom;
  ChatSample(Map<String,UiDocument.Node> nodes){
   int total=0,unlocked=0;
   for(var node:nodes.values()){
    String key=node.key();
    if(!key.startsWith("chat-")||node.action()==null)continue;
    String action=node.action().value();
    var entry=ChatStyles.find(action.substring(action.lastIndexOf('/')+1));
    if(entry==null)continue;
    entries.put(key,entry);
    if(key.startsWith("chat-pick-")){
     total++;
     if(!node.text().endsWith("×"))unlocked++;
     labels.put(key,gradient(entry.text().isEmpty()?entry.name():entry.text(),entry.palette()));
    }
   }
   count="Открыто "+unlocked+" из "+total;
   custom=nodes.get("chat-style").action().value().endsWith("/custom");
   var line=Component.empty();
   for(int i=0;i<6;i++){
    var part=fragment(nodes,i,"");
    if(part.getString().isEmpty())continue;
    if(i==5)line.append(" ");
    line.append(part);
    if(i<=1)line.append(" ");
   }
   line.append(Component.literal("  ›  ").withColor(MUTED&0xffffff));
   var msg=fragment(nodes,6,"Кто со мной в шахту?").copy();
   for(String id:ChatStyles.FORMATS){
    var node=nodes.get("chat-"+id);
    if(node!=null&&node.control() instanceof UiDocument.Toggle toggle&&toggle.checked())
     msg.withStyle(id.equals("format.bold")?net.minecraft.ChatFormatting.BOLD:net.minecraft.ChatFormatting.ITALIC);
   }
   var font=Minecraft.getInstance().font;
   var wrapped=font.split(line.append(msg),475);
   lines=wrapped.subList(0,Math.min(wrapped.size(),3));
  }
  private static Component fragment(Map<String,UiDocument.Node> nodes,int index,String fallback){
   var node=nodes.get("chat-sample-"+index);
   if(node==null||node.action()==null)return Component.literal(fallback);
   String code=node.action().value().substring(node.action().value().lastIndexOf('/')+1);
   String value=node.text().isEmpty()?fallback:node.text();
   if(!code.matches("[0-9a-f]{6}(?:[.][0-9a-f]{6}){0,6}"))return Component.literal(value);
   return gradient(value,Arrays.stream(code.split("[.]")).map(hex->Integer.parseInt(hex,16)).toList());
  }
  private static Component gradient(String text,List<Integer> palette){
   var result=Component.empty();
   int[] chars=text.codePoints().toArray();
   for(int i=0;i<chars.length;i++)
    result.append(Component.literal(Character.toString(chars[i])).withColor(ChatStyles.color(palette,i,chars.length)));
   return result;
  }
 }
 private static double selectedValue(AbstractWidget widget,UiDocument.Numeric range){
  String message=widget.getMessage().getString();
  try{
   double value=Double.parseDouble(message.substring(message.lastIndexOf(':')+1).trim());
   if(Double.isFinite(value))return Math.clamp(value,range.minimum(),range.maximum());
  }catch(NumberFormatException ignored){}
  return range.value();
 }
 private static double position(AbstractWidget widget,UiDocument.Numeric range,boolean seek){
  double value=selectedValue(widget,range);
  if(seek&&value==range.value())return Scenes.playback();
  return (value-range.minimum())/(range.maximum()-range.minimum());
 }
 public boolean paint(AbstractWidget w,GuiGraphics g,int mx,int my){
  String key=keys.get(w);if(key==null)return false;
  boolean keyboard=Minecraft.getInstance().getLastInputType().isKeyboard();
  boolean focus=w.active&&w.isFocused()&&keyboard;
  // RemoteUiScreen already clips and unscales the pointer. The generic widget
  // hover flag checks logical positions against a transformed scissor a second time.
  boolean hot=w.active&&(keyboard?focus:w.isMouseOver(mx,my));
  int x=w.getX(),y=w.getY(),a=w.getWidth(),h=w.getHeight(),cx=x+a/2,cy=y+h/2;
  int color=w.active?(hot?ICE:PAPER):0xff8292a8;
  if(key.equals("$close")){glyph(g,cx,cy,key,hot?0xffff8383:PAPER);if(focus)outline(g,x,y,a,h);return true;}
  var n=nodes.get(key);if(n==null||key.startsWith("sign-line-")||key.equals("preset-name")||key.equals("id-field"))return false;
  if(key.startsWith("id-"))return identity.paint(g,w,n,hot,focus);
  if(hot&&(a<35||key.equals("seek")))hintKey=key;
  String s=n.text();boolean sel=chosen(n);
  float old=highlights.getOrDefault(key,0f);
  float hover=hot?Math.min(1,old+blend):Math.max(0,old-blend);
  highlights.put(key,hover);
  if(PresetPreview.paint(g,n,key,x,y,a,h,sel,hover,focus,font))return true;
  if(w.active)color=0xff000000|Geometry.mix(PAPER,ICE,hover);
  if(key.startsWith("cat.")||key.equals("settings")){
   if(sel||hover>0)box(g,x,y,a,h,sel?0xff23435b:0xff000000|Geometry.mix(0x101521,0x28354a,hover));
   if(sel)box(g,x,y,2,h,ICE);
   glyph(g,x+14,cy,key,sel||hot||key.equals("cat.chat")||key.equals("cat.personalize")?ICE:key.equals("cat.donate")?0xffeec590:MUTED);
   label(g,s,x+29,cy-4,sel?ICE:key.equals("cat.donate")?0xfff0ce99:color);
  }else if(chat!=null&&key.startsWith("chat-sample-"))return true;
  else if(chat!=null&&key.startsWith("chat-pick-")){
   var entry=chat.entries.get(key);if(entry==null)return false;
   box(g,x,y,a,h,sel?0xff274158:0xff000000|Geometry.mix(0x202938,0x35435b,hover));
   if(sel)box(g,x,y,2,h,ICE);
   g.drawString(font,chat.labels.get(key),x+12,y+10,PAPER,false);
   if(s.endsWith("×"))glyph(g,x+a-14,y+14,"locked",MUTED);
   else if(s.endsWith("✓"))glyph(g,x+a-14,y+14,"chat-on",MINT);
   int steps=entry.palette().size()==1?1:24;
   for(int i=0;i<steps;i++){
    int from=i*(a-24)/steps,to=(i+1)*(a-24)/steps;
    box(g,x+12+from,y+h-14,to-from,4,0xff000000|ChatStyles.color(entry,i,steps));
   }
  }else if(chat!=null&&(key.equals("chat-prefix")||key.equals("chat-suffix")||key.equals("chat-style"))){
   var entry=chat.entries.get(key);
   box(g,x,y,a,h,sel?0xff23435b:0xff000000|Geometry.mix(0x222b3b,0x35435b,hover));
   if(sel)box(g,x,y+h-2,a,2,ICE);
   glyph(g,x+17,cy,key,sel||hot?ICE:MUTED);
   label(g,s,x+34,cy-11,sel?ICE:color);
   boolean custom=key.equals("chat-style")&&chat.custom;
   String current=custom?"Своя палитра":entry!=null?entry.name():switch(key){
    case "chat-prefix"->"Без префикса";case "chat-suffix"->"Без суффикса";default->"Обычный текст";};
   label(g,current,x+34,cy+3,entry!=null||custom?MINT:MUTED);
  }else if(chat!=null&&key.equals("chat-apply")){
   boolean offer=n.action()!=null&&n.action().value().startsWith(Catalog.action("donate/"));
   box(g,x,y,a,h,offer?(hot?0xff55446c:0xff3d3451):w.active?(hot?0xff87f1d4:0xff62d5bb):sel?0xff1a403f:0xff293549);
   boolean locked=offer||s.equals("Нет доступа")||s.equals("Награда за вход");
   if(locked||sel)glyph(g,cx-font.width(s)/2-8,cy,locked?"locked":"chat-on",sel?MINT:MUTED);
   center(g,s,cx+(locked||sel?6:0),cy,offer?0xffe8caff:w.active?0xff0c2731:sel?MINT:MUTED);
  }else if(key.startsWith("item.")){
   var c=Catalog.current().find(key.substring(5)).orElse(null);if(c==null)return false;
   int tone=c.rgb()|0xff000000;
   box(g,x,y,a,h,sel?0xff334559:0xff000000|Geometry.mix(0x222b3b,0x35435b,hover));
   if(sel)box(g,x,y,2,h,tone);
   box(g,x+6,cy-20,40,40,0xff151a28);
   g.blit(Identifier.fromNamespaceAndPath("bridge_appearance","textures/gui/wardrobe/"+c.id().split("[.]")[1]+".png"),x+10,cy-16,x+42,cy+16,0f,1f,0f,1f);
   label(g,c.id().equals("skin.absolute_cuteness")?"Арсенал милоты":c.id().equals("skin.impossible_geometry")?"Невозможное":c.name(),x+54,cy-11,sel?(c.id().equals("aura.void_breath")?0xffd5cde6:tone):PAPER);
   boolean lock=s.endsWith("×"),active=s.endsWith("✓");
   int divider=s.indexOf(" · ");
   String rank=divider>0?s.substring(0,divider):"";
   String extra=c.category().equals("skins")&&s.contains(" / 17")?s.substring(divider+3,s.indexOf(" / 17"))+"/17":c.category().equals("death")||c.category().equals("join")?time(c):"";
   label(g,rank+(extra.isEmpty()||active?"":"  ·  "+extra),x+54,cy+4,lock?MUTED:0xffb5c8d8);
   if(lock)glyph(g,x+a-14,cy+8,"locked",MUTED);
   if(active)label(g,c.category().equals("familiars")?"Рядом":c.category().equals("holograms")?"В мире":"Надето",x+a-46,cy+4,MINT);
  }else if(n.control() instanceof UiDocument.Numeric range){
   boolean seek=key.equals("seek");
   double progress=position(w,range,seek);
   double value=range.minimum()+progress*(range.maximum()-range.minimum());
   if(!seek){
    label(g,s,x+4,y+2,color);
    String v=key.startsWith("sign-")?Integer.toString((int)Math.round(value)):(key.equals("acc-range")||key.equals("holo-range"))?(int)Math.round(value)+" м":(key.equals("skin-level")||key.equals("acc-level")||key.equals("holo-glow")||key.equals("scale")||key.equals("aura-level")||key.equals("trail-level"))?(int)Math.round(value)+"%":List.of("Выкл.","Низко","Средне","Высоко").get((int)value);
    label(g,v,x+a-4-font.width(v),y+2,ICE);
   }
   int at=x+4+(int)Math.round(progress*(a-8)),ty=seek?cy:y+18;
   box(g,x+3,ty-2,a-6,4,0xff485872);
   box(g,x+3,ty-2,at-x-3,4,w.active?ICE:MUTED);
   if(!seek)for(int j=1;j<range.maximum()/range.step();j++){
    double u=j*range.step()/(range.maximum()-range.minimum());if(u>=1)break;
    box(g,x+3+(int)Math.round((a-8)*u),ty-3,2,6,0xffb5c8da);
   }
   box(g,at-3,ty-5,6,10,hot?ICE:color);
   if(key.equals("scale")){
    label(g,"75%",x+3,y+30,MUTED);
    center(g,"100%",cx,y+34,MUTED);
    label(g,"125%",x+a-font.width("125%")-3,y+30,MUTED);
   }
  }else if(n.control() instanceof UiDocument.Toggle toggle&&!key.equals("preview-sound")){
   boolean on=toggle.checked();label(g,s,x+4,cy-4,color);
   float last=toggles.getOrDefault(key,on?1f:0f);
   float state=on?Math.min(1,last+blend):Math.max(0,last-blend);
   toggles.put(key,state);
   double eased=Geometry.smooth(0,1,state);
   box(g,x+a-33,cy-7,29,14,0xff000000|Geometry.mix(0x49566c,0x23856f,eased));
   box(g,x+a-31+(int)Math.round(15*eased),cy-5,10,10,0xff000000|Geometry.mix(PAPER,MINT,eased));
  }else if(a<35){
   if(hot)box(g,x,y,a,h,0xff33475d);
   String symbol=s.equals("Пауза")?"pause":key;
   if(n.control() instanceof UiDocument.Toggle t)symbol=t.checked()?"sound":"mute";
   glyph(g,cx,cy,symbol,color);
  }else{
   boolean equip=key.equals("equip")&&w.active;
   box(g,x,y,a,h,equip?(hot?0xff87f1d4:0xff62d5bb):hot?0xff405977:0xff2b374b);
   box(g,x,y+h-2,a,2,0x50050916);
   boolean locked=key.equals("equip")&&!w.active;
   if(locked)glyph(g,cx-font.width(s)/2-8,cy,"locked",MUTED);
   center(g,s,cx+(locked?6:0),cy,equip?0xff0c2731:locked?MUTED:color);
  }
  if(focus)outline(g,x,y,a,h);
  return true;
 }
 private static void outline(GuiGraphics g,int x,int y,int width,int height){
  int gold=0xffffd78c;
  box(g,x,y,width,1,gold);box(g,x,y+height-1,width,1,gold);
  box(g,x,y+1,1,height-2,gold);box(g,x+width-1,y+1,1,height-2,gold);
 }
}

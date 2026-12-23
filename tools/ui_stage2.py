exec(open(__file__.replace('ui_stage2.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
import json
put('minecraft-common/src/main/java/dev/expertbridge/mixin/KeyMappingAccessor.java',r'''
package dev.expertbridge.mixin;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor { @Accessor("key") InputConstants.Key bridge$key(); }
''')
p=ROOT/'minecraft-common/src/main/resources/expertbridge.mixins.json';s=json.loads(p.read_text());s['client'].append('KeyMappingAccessor');p.write_text(json.dumps(s))
put('minecraft-common/src/main/java/dev/expertbridge/client/BridgeButton.java',r'''
package dev.expertbridge.client;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
/** Native focus, narration and keyboard activation, with ExpertBridge palette. */
public final class BridgeButton extends Button {
 private final int accent;
 public BridgeButton(int x,int y,int w,int h,Component label,int accent,OnPress onPress){super(x,y,w,h,label,onPress,DEFAULT_NARRATION);this.accent=accent;}
 @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
  boolean focus=isHoveredOrFocused();int border=active?(focus?accent:0xff48465c):0xff34333f;
  g.fill(getX(),getY(),getX()+width,getY()+height,border);
  g.fill(getX()+1,getY()+1,getX()+width-1,getY()+height-1,focus?0xff292637:0xff1b1a25);
  if(focus)g.fill(getX()+2,getY()+3,getX()+4,getY()+height-3,accent);
  g.drawCenteredString(net.minecraft.client.Minecraft.getInstance().font,getMessage(),getX()+width/2,getY()+(height-8)/2,active?0xfff7f4ff:0xff767480);
 }
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/client/BridgeScreen.java',r'''
package dev.expertbridge.client;
import dev.expertbridge.api.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;
public final class BridgeScreen extends Screen {
 private final boolean consent;private long revision;private int page,category;
 private String query="";private EditBox search;private List<ActionDefinition> rows=List.of();private List<String> categories=List.of();
 private int left,contentWidth,listY,capacity;
 public BridgeScreen(boolean consent){super(Component.literal("ExpertBridge"));this.consent=consent;}
 public void refresh(){rebuildWidgets();}
 private void button(int x,int y,int w,int h,Component text,int color,Runnable action){addRenderableWidget(new BridgeButton(x,y,w,h,text,color,b->action.run()));}
 private static Component t(String key,Object... args){return ClientBridge.text(key,args);}
 private static String localized(String key){return Component.translatable(key).getString();}
 @Override protected void init(){
  contentWidth=Math.min(620,width-24);left=(width-contentWidth)/2;listY=consent?92:103;capacity=Math.max(1,(height-listY-65)/38);
  categories=ClientBridge.actions.values().stream().map(ActionDefinition::category).distinct().sorted().toList();if(category>categories.size())category=0;
  if(consent){
   String[] labels={"once","remember","deny"};int w=(contentWidth-12)/3;
   for(int i=0;i<3;i++){int choice=i==0?1:i==1?2:0;button(left+i*(w+6),height-36,w,24,t(labels[i]),i==2?0xffff95c8:0xff79dfff,()->ClientBridge.consent(choice));}
   rows=ClientBridge.actions.values().stream().toList();
  }else{
   search=new EditBox(font,left,70,contentWidth/2-4,22,t("search"));search.setMaxLength(96);search.setValue(query);search.setHint(t("search"));search.setResponder(value->{query=value;page=0;refresh();setFocused(search);});addRenderableWidget(search);
   button(left+contentWidth/2+3,70,contentWidth/2-3,22,category==0?t("all_categories"):Component.literal(localized(categories.get(category-1))),0xffd1b8ff,()->{category=(category+1)%(categories.size()+1);page=0;refresh();});
   rows=ClientBridge.actions.values().stream().filter(a->category==0||a.category().equals(categories.get(category-1))).filter(a->(localized(a.name())+" "+localized(a.category())+" "+a.id()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))).toList();
   if(page*capacity>=rows.size())page=Math.max(0,(rows.size()-1)/capacity);
   for(int i=page*capacity;i<Math.min(rows.size(),(page+1)*capacity);i++){
    var a=rows.get(i);int y=listY+(i-page*capacity)*38;int controls=Math.min(170,contentWidth/2);int bindW=controls-58;
    String keys=String.join(" + ",ClientBridge.binding(a).stream().map(ClientBridge::keyName).toList());if(keys.isEmpty())keys="—";
    var bind=new BridgeButton(left+contentWidth-controls,y+2,bindW,22,ClientBridge.capturing!=null&&ClientBridge.capturing.equals(a.id())?t("waiting"):Component.literal(keys),0xff79dfff,b->{ClientBridge.capturing=a.id();refresh();});bind.setTooltip(Tooltip.create(t("bind_help")));addRenderableWidget(bind);
    var hide=new BridgeButton(left+contentWidth-54,y+2,25,22,Component.literal(ClientBridge.hidden(a)?"+":"−"),0xffff95c8,b->ClientBridge.hide(a));hide.setTooltip(Tooltip.create(t(ClientBridge.hidden(a)?"show":"hide")));addRenderableWidget(hide);
    var reset=new BridgeButton(left+contentWidth-26,y+2,26,22,Component.literal("↺"),0xffd1b8ff,b->ClientBridge.reset(a));reset.setTooltip(Tooltip.create(t("reset")));addRenderableWidget(reset);
   }
   int btnW=(contentWidth-12)/3;
   button(left,height-36,btnW,24,t(ClientBridge.state==ClientState.DENIED?"allow":"revoke"),0xffff95c8,()->{if(ClientBridge.state==ClientState.DENIED)minecraft.setScreen(new BridgeScreen(true));else{ClientBridge.revoke();refresh();}});
   button(left+btnW+6,height-36,btnW,24,t("reset_all"),0xffd1b8ff,()->{for(var a:ClientBridge.actions.values())ClientBridge.reset(a);});
   button(left+2*(btnW+6),height-36,btnW,24,t("close"),0xff79dfff,this::onClose);
  }
  if(rows.size()>capacity){button(left,height-61,25,18,Component.literal("<"),0xffd1b8ff,()->{page=Math.max(0,page-1);refresh();});button(left+contentWidth-25,height-61,25,18,Component.literal(">"),0xffd1b8ff,()->{page=Math.min((rows.size()-1)/capacity,page+1);refresh();});}
  revision=ClientBridge.actions.hashCode();
 }
 @Override public void tick(){if(revision!=ClientBridge.actions.hashCode())refresh();}
 @Override public void render(GuiGraphics g,int mx,int my,float dt){
  g.fill(0,0,width,height,0xf5101018);g.fill(0,0,width,2,0xff79dfff);g.fill(width*3/4,0,width,2,0xffff95c8);
  g.drawString(font,title,left,17,0xff79dfff);g.drawString(font,Component.literal("KEYBINDS / 1.0.0-dev"),left+font.width(title)+12,18,0xffd1b8ff);
  String identity=ClientBridge.origin+" · "+ClientBridge.network+" / "+ClientBridge.server;g.drawString(font,font.plainSubstrByWidth(identity,contentWidth),left,36,0xffe9e4f4);
  g.drawString(font,t(consent?"consent":"subtitle",ClientBridge.state.name()),left,52,0xffb9b4c9);
  if(rows.isEmpty())g.drawCenteredString(font,t("empty"),width/2,listY+12,0xffd1b8ff);
  for(int i=page*capacity;i<Math.min(rows.size(),(page+1)*capacity);i++){
   var a=rows.get(i);int y=listY+(i-page*capacity)*38;g.fill(left,y,left+contentWidth,y+34,0xff1b1a25);g.fill(left,y,left+2,y+34,ClientBridge.hidden(a)?0xff726b82:0xff79dfff);
   int textW=consent?contentWidth-14:contentWidth-Math.min(170,contentWidth/2)-12;
   g.drawString(font,font.plainSubstrByWidth(localized(a.name()),textW),left+7,y+5,0xfff8f5ff);
   String detail=consent?localized(a.category())+" · "+a.scope():localized(a.category())+(ClientBridge.hidden(a)?" · "+t("hidden").getString():"");
   String conflict=consent?"":ClientBridge.conflicts(a);if(!conflict.isEmpty())detail="! "+t("conflict").getString()+": "+conflict;
   g.drawString(font,font.plainSubstrByWidth(detail,textW),left+7,y+20,conflict.isEmpty()?0xffc0b5d6:0xffffa7d3);
   if(mx>=left&&mx<=left+textW&&my>=y&&my<y+34)setTooltipForNextRenderPass(Component.literal(localized(a.description())+" ["+a.id()+"]"));
  }
  if(rows.size()>capacity)g.drawCenteredString(font,Component.literal((page+1)+" / "+((rows.size()+capacity-1)/capacity)),width/2,height-57,0xffd1b8ff);
  super.render(g,mx,my,dt);
  if(ClientBridge.capturing!=null){g.fill(left,listY-15,left+contentWidth,listY,0xff392737);g.drawString(font,t("capture"),left+3,listY-12,0xffffb1da);}
  if(!ClientBridge.error().isEmpty())g.drawCenteredString(font,Component.literal(ClientBridge.error()),width/2,height-12,0xffffa5d6);
 }
 @Override public boolean isPauseScreen(){return false;}
 @Override public boolean shouldCloseOnEsc(){return !consent&&ClientBridge.capturing==null;}
 @Override public void onClose(){ClientBridge.capturing=null;minecraft.setScreen(null);}
}
''')
p=ROOT/'minecraft-common/src/main/java/dev/expertbridge/client/ClientBridge.java';s=p.read_text().replace('private static final InputEngine input','private static InputEngine input')
s=s.replace('mc.execute(()->profiles=p);','mc.execute(()->{profiles=p;input.reset();input=new InputEngine(p.timing("double-press-ms",250),p.timing("hold-ms",300),(id,type)->{if(allowed&&state==ClientState.ACTIVE)send(new Wire.Input(epoch,seq++,id,type));});});')
s=s.replace('if(ActionDefinition.validKey(key)&&capture.size()<4)capture.add(key);','if(key==GLFW.GLFW_KEY_DELETE||key==GLFW.GLFW_KEY_BACKSPACE){var a=actions.get(capturing);if(a!=null)bind(a,List.of());capturing=null;capture.clear();screen.refresh();return;}if(ActionDefinition.validKey(key)&&capture.size()<4)capture.add(key);')
s=s.replace('input.configure(actions.values().stream().filter(a->!hidden(a)).map(a->new InputEngine.Bound(a,binding(a))).toList());','input.configure(actions.values().stream().filter(a->!hidden(a)).map(a->new InputEngine.Bound(a,binding(a))).toList());if(Minecraft.getInstance().screen instanceof BridgeScreen screen)screen.refresh();')
s=s.replace('public static Component text(',r'''public static String conflicts(ActionDefinition a){
  var keys=binding(a);if(keys.isEmpty())return "";var names=new ArrayList<String>();
  for(var other:actions.values())if(!other.id().equals(a.id())&&!hidden(other)&&new HashSet<>(binding(other)).equals(new HashSet<>(keys)))names.add(Component.translatable(other.name()).getString());
  for(var mapping:Minecraft.getInstance().options.keyMappings){var key=((dev.expertbridge.mixin.KeyMappingAccessor)(Object)mapping).bridge$key();int code=key.getType()==com.mojang.blaze3d.platform.InputConstants.Type.MOUSE?-1-key.getValue():key.getValue();if(keys.contains(code))names.add(Component.translatable(mapping.getName()).getString());}
  if(keys.contains(GLFW.GLFW_KEY_F8))names.add("ExpertBridge F8");return String.join(", ",names);
 }
 public static Component text(''')
p.write_text(s)
p=ROOT/'core/src/main/java/dev/expertbridge/core/Profiles.java';s=p.read_text().replace('private static String key(', 'public synchronized long timing(String name,long fallback){try{long n=Long.parseLong(values.getProperty("input."+name,Long.toString(fallback)));return n>=1&&n<=5000?n:fallback;}catch(NumberFormatException ex){return fallback;}}\n private static String key(');p.write_text(s)
translations={
'en_us':{'once':'Allow once','remember':'Remember','deny':'Deny','consent':'Allow this source to receive the listed actions?','revoke':'Revoke trust','close':'Close','capture':'Press keys; Escape cancels, Delete unbinds.','search':'Search actions…','all_categories':'All categories','reset':'Reset binding','reset_all':'Reset all','hidden':'hidden','show':'Show action','hide':'Hide action','conflict':'Conflict','empty':'No available actions','waiting':'Press keys…','allow':'Manage trust','bind_help':'Assign a key or chord. Escape cancels, Delete unbinds.','subtitle':'Server actions · F8 · %s'},
'ru_ru':{'once':'Один раз','remember':'Запомнить','deny':'Отказать','consent':'Разрешить этому источнику получать указанные действия?','revoke':'Отозвать доверие','close':'Закрыть','capture':'Нажми клавиши; Escape — отмена, Delete — убрать бинд.','search':'Поиск действий…','all_categories':'Все категории','reset':'Сбросить назначение','reset_all':'Сбросить всё','hidden':'скрыто','show':'Показать действие','hide':'Скрыть действие','conflict':'Конфликт','empty':'Нет доступных действий','waiting':'Нажми клавиши…','allow':'Управление доверием','bind_help':'Назначь клавишу или сочетание. Escape — отмена, Delete — убрать.','subtitle':'Действия сервера · F8 · %s'}}
for lang,values in translations.items():put('minecraft-common/src/main/resources/assets/expertbridge/lang/'+lang+'.json',json.dumps({'expertbridge.'+k:v for k,v in values.items()},ensure_ascii=False,indent=2))

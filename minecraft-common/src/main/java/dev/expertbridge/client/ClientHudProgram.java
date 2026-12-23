package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.util.*;

/** Generic read-only drawing interpreter. Never evaluates scene poses or submits network actions. */
final class ClientHudProgram {
 private UiHudProgram program;
 private final UiHudMath.Tracks tracks = new UiHudMath.Tracks();
 private final Map<String, Component> text = new HashMap<>();
 private List<Identifier> textures = List.of();
 private double[] values = new double[0];
 ClientHudProgram(UiHudProgram program){update(program);}
 void update(UiHudProgram next) {
  program = next;
  var m = Minecraft.getInstance();
  tracks.update(next, m.level == null ? 0 : m.level.getGameTime());
  textures = next.assets().stream().map(asset -> Identifier.parse(asset.texture())).toList();
  if (values.length != next.scalars().size()) values = new double[next.scalars().size()];
  text.clear();
  if (next.keyBindings().isEmpty()) next.text().forEach((key, value) -> text.put(key, Component.literal(value)));
 }
 void clear(){tracks.clear();}
 private boolean ready() {
  for (var id : textures) if (!ClientResourcePacks.contains(id)) return false;
  return true;
 }
 void render(GuiGraphics g,int width,int height){
  var m=Minecraft.getInstance();if(m.player==null||m.level==null||!ready())return;
  float partial=m.getDeltaTracker().getGameTimeDeltaPartialTick(false);double now=m.level.getGameTime()+(double)partial;
  var contact=program.contact()==null?ClientAvatarFreeTouchInput.HudState.ABSENT:ClientAvatarFreeTouchInput.hud(program.contact().owner(),program.contact().scene());
  if (!program.keyBindings().isEmpty())
   program.text().forEach((key, value) -> text.put(key, Component.literal(ClientUiKeyLabels.resolve(value, program.keyBindings()))));
  double[] v;
  try{v=UiHudMath.evaluate(program,input->switch(input){
   case WIDTH->width;case HEIGHT->height;case GUI_SCALE->m.getWindow().getGuiScale();
   case WORLD_TICK->m.level.getGameTime();case PARTIAL_TICK->partial;case MAX_HEALTH->m.player.getMaxHealth();case ABSORPTION->m.player.getAbsorptionAmount();case ARMOR->m.player.getArmorValue();
   case CONTACT_PRESENT->contact.present()?1:0;case CONTACT_HELD->contact.held()?1:0;case CONTACT_ZONE->contact.zone();case CONTACT_MODE->contact.mode();
  },key->m.font.width(text.get(key)),key->tracks.sample(key,now), values);}catch(IllegalArgumentException invalid){return;}
  float scale=(float)v[program.scale()];if(!Float.isFinite(scale)||scale<=0||scale>16)return;
  g.pose().pushMatrix();g.pose().scale(scale,scale);int clips=0;
  try{for(var d:program.draws()){
    if(d.condition()!=-1&&v[d.condition()]==0)continue;
    int x=coordinate(v[d.x()]),y=coordinate(v[d.y()]),w=coordinate(v[d.width()]),h=coordinate(v[d.height()]),color=(int)v[d.color()];
    switch(d.primitive()){
     case FILL->{if(w>0&&h>0)g.fill(x,y,x+w,y+h,color);}
     case SLICE->{if(w>0&&h>0){var s=program.assets().get(d.asset());var id=textures.get(d.asset());for(var b:UiStyledLayout.slices(s,new UiStyledLayout.Rect(x,y,w,h)))g.blit(id,b.x(),b.y(),b.x()+b.width(),b.y()+b.height(),(float)b.u()/s.textureWidth(),(float)(b.u()+b.sourceWidth())/s.textureWidth(),(float)b.v()/s.textureHeight(),(float)(b.v()+b.sourceHeight())/s.textureHeight());}}
     case TEXT_CENTER->{if(w>0){var line=text.get(d.text());float fit=Math.min(1F,(float)w/Math.max(1,m.font.width(line)));g.pose().pushMatrix();try{g.pose().translate(x,y);g.pose().scale(fit,fit);g.drawCenteredString(m.font,line,0,0,color);}finally{g.pose().popMatrix();}}}
     case CLIP_BEGIN->{g.enableScissor(x,y,x+Math.max(0,w),y+Math.max(0,h));clips++;}
     case CLIP_END->{g.disableScissor();clips--;}
    }
   }
  }finally{while(clips-->0)g.disableScissor();g.pose().popMatrix();}
 }
 private static int coordinate(double v){return (int)Math.clamp(v,-65536,65536);}
}

package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.*;
import net.minecraft.resources.Identifier;
import java.util.*;
import java.util.function.*;

/** Modal bounded controls using only the existing scene timeline and native world tick. */
final class SceneOverlayController {
 private UiDocument doc;private UiSceneOverlay model;private final BiConsumer<UiDocument.Node,String> submit;
 private final UiSceneOverlayMath.Input input=new UiSceneOverlayMath.Input();
 private final Map<String,net.minecraft.client.gui.components.Button> nativeButtons=new LinkedHashMap<>();
 net.minecraft.client.gui.components.Button shortcutButton(String key) { return nativeButtons.get(key); }
 private Map<String,UiStyledLayout.Rect> boxes=Map.of();private int width,height;private long lastSend=-1;
 private final UiSceneOverlayMath.AudioState audioState=new UiSceneOverlayMath.AudioState();private final Map<String,UUID> sounds=new HashMap<>();private boolean ready;
 SceneOverlayController(UiDocument doc,BiConsumer<UiDocument.Node,String> send){submit=send;update(doc);}
 void update(UiDocument d){var p=(UiSceneOverlay)d.root().control();if(model!=null&&(!model.reference().equals(p.reference())||model.phase()!=p.phase()))audioState.resetCrossings();doc=d;model=p;input.update(p);layout();}
 private void layout(){try{boxes=UiStyledLayout.evaluate(model.layout(),width,height);}catch(RuntimeException invalid){boxes=Map.of();ready=false;}}
 boolean closeKey(int key){if(key==256)return true;if(model.closeBinding()==null)return false;var action=ClientBridge.actions.get(model.closeBinding());if(action==null||ClientBridge.hidden(action))return false;var keys=ClientBridge.binding(action);if(!keys.contains(key))return false;long window=Minecraft.getInstance().getWindow().handle();return keys.stream().allMatch(k->k==key||(k<0?org.lwjgl.glfw.GLFW.glfwGetMouseButton(window,-k-1):org.lwjgl.glfw.GLFW.glfwGetKey(window,k))==org.lwjgl.glfw.GLFW.GLFW_PRESS);}
 java.util.List<net.minecraft.client.gui.components.Button> controls(int w,int h){
  width=w;height=h;layout();var ordered=new java.util.ArrayList<net.minecraft.client.gui.components.Button>();var wanted=new HashSet<String>();
  for(var z:model.zones())if(!z.action().isEmpty()&&doc.index().containsKey(z.action())){var rect=boxes.get(z.box());if(rect==null)continue;String action=z.action();wanted.add(action);var button=nativeButtons.computeIfAbsent(action,k->net.minecraft.client.gui.components.Button.builder(Component.literal(z.label()),ignored->activate(k)).bounds(rect.x(),rect.y(),Math.max(1,rect.width()),Math.max(1,rect.height())).build());button.setX(rect.x());button.setY(rect.y());button.setWidth(Math.max(1,rect.width()));button.setHeight(Math.max(1,rect.height()));button.setMessage(Component.literal(z.label()));button.active=ready&&z.enabled();ordered.add(button);}
  nativeButtons.keySet().retainAll(wanted);return List.copyOf(ordered);
 }
 private void activate(String action){if(!ready)return;var z=model.zones().stream().filter(zone->zone.action().equals(action)).findFirst().orElse(null);if(z==null||!z.enabled())return;var node=doc.index().get(action);if(node==null)return;input.press(model,z);send();submit.accept(node,z.value());}
 boolean hideHud(){return model.hideHud();}
 private void send(){submit.accept(doc.root(),Integer.toString(input.mask()));}
 void clear(){input.clear();for(UUID handle:sounds.values())ClientAudioBank.stopRelative(handle);sounds.clear();audioState.clear();}
 void removed(boolean remote){input.clear();if(!remote)send();clear();}
 void tick(boolean focused){var mc=Minecraft.getInstance();if(mc.level==null){clear();return;}if(!focused&&(input.mask()&model.releaseMask())!=0){input.release(model);send();}long now=mc.level.getGameTime();if(now-model.snapshotTick()>model.staleTicks()){clear();mc.setScreen(null);return;}if(now-lastSend>=model.heartbeatTicks()){lastSend=now;if(!focused||!ready)input.clear();send();}}
 boolean click(double x,double y,int button){if(button!=0||!ready)return true;UiSceneOverlay.Zone hit=null;for(var z:model.zones())if(boxes.getOrDefault(z.box(),new UiStyledLayout.Rect(0,0,0,0)).hit(x,y)){hit=z;break;}if(hit!=null&&(!hit.enabled()||!hit.action().isEmpty()))return true;input.press(model,hit);send();return true;}
 boolean release(int button){if(button==0){input.release(model);send();}return true;}
 private Component text(String value,String font){return font.isEmpty()?Component.literal(value):Component.literal(value).withStyle(Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(font))));}
 private boolean assets(){var id=Identifier.parse(model.layout().panel().texture());return ClientResourcePacks.ready(id.getNamespace())&&ClientResourcePacks.contains(id);}
 private void audio(double age,float world,boolean paused){for(int i:audioState.due(model.audio(),age,world,paused)){var a=model.audio().get(i);String key=a.event()+":"+i;UUID handle=ClientAudioBank.playRelative(a.event(),(input.mask()&a.selectedMask())!=0?a.selectedGain():a.gain(),a.pitch());if(handle!=null)sounds.put(key,handle);}}

 void render(GuiGraphics g,int w,int h,int mx,int my,float partial){var mc=Minecraft.getInstance();if(w!=width||h!=height){width=w;height=h;layout();}var sample=ClientAnimations.mediaSample(model.actor(),model.reference());ready=sample!=null&&assets();for(var zone:model.zones()){var button=nativeButtons.get(zone.action());if(button!=null)button.active=ready&&zone.enabled();}if(!ready){input.clear();return;}double age=sample.elapsedTicks()+model.timelineOffsetTicks();float world=(float)mc.level.getGameTime()+partial;audio(age,world,sample.paused()||mc.isPaused());var font=mc.font;
  for(var z:model.zones()){var r=boxes.get(z.box());if(r==null)continue;var button=nativeButtons.get(z.action());boolean hover=z.enabled()&&(r.hit(mx,my)||button!=null&&button.isFocused()),selected=(input.mask()&z.selectedMask())!=0;float light=z.emphasized()?1:!z.enabled()?.43F:(!hover&&!selected?.78F:1);if(z.panel())panel(g,r,z.corner(),light,z.selectedMask()!=0&&(hover||selected));String label=selected&&!z.selectedLabel().isEmpty()?z.selectedLabel():z.label();var t=text(label,model.layout().font());var labelStyle=z.labelStyle();float scale=labelStyle!=null&&!labelStyle.fit()?1:Math.min(1,(r.width()-(labelStyle==null?24F:labelStyle.padding()))/Math.max(1,font.width(t)));float labelHeight=labelStyle==null?9:labelStyle.height();g.pose().pushMatrix();g.pose().translate(r.x()+(labelStyle!=null&&labelStyle.integralPosition()?r.width()/2:r.width()/2F),r.y()+(labelStyle!=null&&labelStyle.integralPosition()?(float)Math.floor((r.height()-labelHeight*scale)/2):(r.height()-labelHeight*scale)/2));g.pose().scale(scale,scale);g.drawCenteredString(font,t,0,0,z.enabled()?(hover&&labelStyle!=null?labelStyle.hoverColor():z.textColor()):z.disabledColor());g.pose().popMatrix();}
  var hint=boxes.get("$hint");if(hint!=null){int y=hint.y();for(var line:font.split(text(model.hint(),model.layout().font()),Math.max(1,hint.width())).stream().limit(2).toList()){g.drawString(font,line,(w-font.width(line))/2,y,model.layout().palette().hint(),true);y+=10;}}
  if(!model.footer().isEmpty())g.drawCenteredString(font,text(model.footer(),model.layout().font()),w/2,h-12,model.layout().palette().text());
  var progress=boxes.get("$progress");if(progress!=null&&model.shutter().snapshot()>0){int filled=(int)(progress.width()*model.shutter().snapshot()/model.shutter().limit());g.fill(progress.x(),progress.y(),progress.x()+filled,progress.y()+progress.height(),model.layout().palette().fill());}
  for(var c:model.captions())if(UiSceneOverlayMath.captionVisible(c,age)){float alpha=UiSceneOverlayMath.envelope(c.alpha(),age);if(alpha<=.01F)continue;var text=text(c.text(),c.font());float scale=Math.max(.8F,Math.min(1.05F,Math.min(w/480F,h/270F)));scale=Math.min(scale,(w-24F)/Math.max(1,font.width(text)));float bottom=Math.min(h*.8F,Math.max(0,h-72)-6F);g.pose().pushMatrix();g.pose().translate((w-font.width(text)*scale)/2,bottom-20*scale);g.pose().scale(scale,scale);g.drawString(font,text,0,0,Math.round(alpha*255)<<24|c.color(),true);g.pose().popMatrix();}
  float closed=UiSceneOverlayMath.shutter(model,input.mask(),world,age);for(var f:UiSceneOverlayMath.shutterFills(w,h,closed,model.shutter()))g.fill(f.x1(),f.y1(),f.x2(),f.y2(),f.color());
  if(model.showWaiting())g.drawCenteredString(font,text(model.waiting(),model.layout().font()),w/2,h-30,0xffaf94ac);
 }
 private void panel(GuiGraphics g,UiStyledLayout.Rect r,int corner,float light,boolean selected){var grid=model.grid();var vars=Map.of("W",(double)r.width(),"H",(double)r.height(),"C",(double)corner);int[] x=grid.targetX().stream().mapToInt(e->(int)UiStyledLayout.number(e,vars)).toArray(),y=grid.targetY().stream().mapToInt(e->(int)UiStyledLayout.number(e,vars)).toArray();var texture=model.layout().panel();var id=Identifier.parse(texture.texture());int tint=0xff000000|Math.round(light*255)<<16|Math.round((selected?.82F:light)*255)<<8|Math.round((selected?.92F:light)*255);for(int row=0;row<y.length-1;row++)for(int col=0;col<x.length-1;col++){int dw=x[col+1]-x[col],dh=y[row+1]-y[row];if(dw<=0||dh<=0)continue;g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,id,r.x()+x[col],r.y()+y[row],grid.x().get(col),grid.y().get(row),dw,dh,grid.x().get(col+1)-grid.x().get(col),grid.y().get(row+1)-grid.y().get(row),texture.textureWidth(),texture.textureHeight(),tint);}}
}

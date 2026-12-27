package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.util.UUID;
import static java.lang.Math.*;

final class FamiliarWheel extends Screen {
 final UUID target;
 private final FamiliarEvent event;
 private final Familiars.Definition def;
 private final float distance;
 private final long opened=System.nanoTime();
 private final double[] hover;
 private long last=opened;
 FamiliarWheel(FamiliarEvent event,Familiars.Definition def,float distance){
  super(Component.literal(def.item().name()));target=event.id();this.event=event;this.def=def;this.distance=distance;hover=new double[def.actions().size()];
 }
 @Override public void tick(){
  if(System.nanoTime()-opened>29_000_000_000L)onClose();
 }
 @Override public boolean isPauseScreen(){return false;}
 double radius(){return min(128,min(width*.41,height*.38));}
 int pick(double x,double y){
  double dx=x-width*.5,dy=y-height*.5,r=hypot(dx,dy)/radius();
  if(r<.34||r>1.04)return -1;
  double angle=atan2(dx,-dy)/(PI*2);
  return Math.floorMod((int)floor(angle*hover.length+.5),hover.length);
 }
 @Override public boolean mouseClicked(MouseButtonEvent ev,boolean twice){
  int i=pick(ev.x(),ev.y());
  if(ev.button()==0&&i>=0){
   FamiliarWorld.send(new FamiliarEvent.Request(target,event.revision(),def.actions().get(i).id(),distance));
   onClose();return true;
  }
  return super.mouseClicked(ev,twice);
 }
 private static void disc(GuiGraphics g,int x,int y,int r,int tint){
  for(int h=-r;h<=r;h++){int k=(int)sqrt(r*r-h*h);g.fill(x-k,y+h,x+k+1,y+h+1,tint);}
 }
 @Override public void render(GuiGraphics g,int mx,int my,float delta){
  int x=width/2,y=height/2,selected=pick(mx,my),accent=def.item().rgb();
  long now=System.nanoTime();double blend=clamp((now-last)/105e6,0,1);last=now;
  int r=(int)(radius()*(.65+.35*Geometry.smooth(0,.15,(now-opened)*1e-9)));
  int n=hover.length;
  disc(g,x,y,r+3,0x99091220);
  for(int i=0;i<n;i++){
   double a=2*PI*i/n;hover[i]+=((i==selected?1:0)-hover[i])*blend;
   int fill=0xef000000|Geometry.mix(0x182338,Geometry.mix(0x182338,accent,.37),hover[i]);
   for(int line=-r;line<=r;line++){
    int right=(int)sqrt(r*r-line*line);
    int left=abs(line)<r*.35?(int)sqrt(r*r*.1225-line*line):0;
    for(int s:new int[]{-1,1}){
     double lo=a-PI/n+.019,hi=a+PI/n-.019;
     double minX=left,maxX=right;
     double c1=s*cos(lo),c2=-s*cos(hi);
     if(abs(c1)<1e-8){if(line*sin(lo)<0)continue;}
     else if(c1>0)minX=max(minX,-line*sin(lo)/c1);else maxX=min(maxX,-line*sin(lo)/c1);
     if(abs(c2)<1e-8){if(-line*sin(hi)<0)continue;}
     else if(c2>0)minX=max(minX,line*sin(hi)/c2);else maxX=min(maxX,line*sin(hi)/c2);
     if(maxX>minX){int begin=x+s*(int)ceil(minX),end=x+s*(int)floor(maxX);g.fill(min(begin,end),y+line,max(begin,end)+1,y+line+1,fill);}
    }
   }
   int bx=x+(int)(sin(a)*r*.69),by=y-(int)(cos(a)*r*.69);
   int color=i==selected?0xffffffff:0xff000000|accent;
   var action=def.actions().get(i);
   String glyph=switch(action){case PET->"♥";case FEED->"◆";case SLEEP->"☾";case BREATH->"✦";case WIND->"⚙";case REWIND->"◀◀";case HOLD->"♡";case SHOULDER->"↑";case SCARE->"!";default->"✧";};
   g.drawCenteredString(font,glyph,bx,by-11,color);
   String label=action==Familiars.Action.SLEEP?switch(def.motion()){case PERCH,DRIFT->"Отдыхать";default->"Спать";}:action.title;
   if(action.id().equals(event.clip()))label=event.clip().equals("hold")?"Отпустить":"С плеча";
   float scale=(float)min(1,r*.69/max(1,font.width(label)));
   g.pose().pushMatrix();g.pose().translate(bx,by+3);g.pose().scale(scale,scale);
   g.drawCenteredString(font,label,0,0,i==selected?0xffffffff:0xffdce7f3);g.pose().popMatrix();
  }
  disc(g,x,y,(int)(r*.31),0xff000000|accent);disc(g,x,y,(int)(r*.31)-1,0xff121a29);
  int d=min(22,r/5);
  g.blit(Identifier.parse("bridge_appearance:textures/gui/wardrobe/"+def.model()+".png"),x-d,y-d,x+d,y+d,0f,1f,0f,1f);
  g.drawCenteredString(font,event.name().isBlank()?def.item().name():event.name(),x,y-r-16,0xff000000|accent);
  g.drawCenteredString(font,selected<0?"Выбери действие   ·   Esc":def.actions().get(selected).id().equals(event.clip())?"Вернуться к обычному движению":def.actions().get(selected).hint,x,y+r+10,0xffffffff);
 }
}

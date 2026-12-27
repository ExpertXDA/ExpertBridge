package dev.expertbridge.appearance.client;



import dev.expertbridge.appearance.common.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.util.List;
import static java.lang.Math.*;

import dev.expertbridge.appearance.common.Accessories.Mood;
import net.minecraft.client.input.KeyEvent;

final class EmotionWheel extends Screen {
 private final double[] hover=new double[12];
 private final long opened=System.nanoTime();
 private long last=opened;
 private int selected=-1;
 private final List<Integer> chord;
 EmotionWheel(List<Integer> chord){super(Component.literal("Эмоции"));this.chord=List.copyOf(chord);}
 @Override public void tick(){if(!AccessoryWorld.ready()||System.nanoTime()-opened>30000000000L)onClose();}
 private void finish(){AccessoryWorld.choose(selected);onClose();}
 @Override public boolean keyReleased(KeyEvent event){
  if(chord.contains(event.key())){finish();return true;}
  return super.keyReleased(event);
 }
 @Override public boolean mouseReleased(MouseButtonEvent event){
  if(chord.contains(-1-event.button())){finish();return true;}
  return super.mouseReleased(event);
 }
 @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
  if(e.button()!=0)return super.mouseClicked(e,twice);
  selected=pick(e.x(),e.y());
  if(selected>=0)finish();
  return true;
 }
 @Override public boolean isPauseScreen(){return false;}
 double radius(){return min(128,min(width*.41,height*.38));}
 int pick(double x,double y){
  double dx=x-width*.5,dy=y-height*.5,r=hypot(dx,dy)/radius();
  if(r<.34||r>1.04)return -1;
  double angle=atan2(dx,-dy)/(PI*2);
  return Math.floorMod((int)floor(angle*hover.length+.5),hover.length);
 }
 private static void disc(GuiGraphics g,int x,int y,int r,int tint){
  for(int h=-r;h<=r;h++){int k=(int)sqrt(r*r-h*h);g.fill(x-k,y+h,x+k+1,y+h+1,tint);}
 }
 @Override public void render(GuiGraphics g,int mx,int my,float delta){
  int x=width/2,y=height/2,selected=pick(mx,my),accent=selected<0?0xb5dae8:Mood.values()[selected].rgb;this.selected=selected;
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

   int d=(int)(r*.127);
   icon(g,i,bx,by,d);
  }
  disc(g,x,y,(int)(r*.34),0xff000000|accent);disc(g,x,y,(int)(r*.34)-1,0xff121a29);
  if(selected>=0)icon(g,selected,x,y-8,(int)(r*.13));
  g.drawCenteredString(font,selected<0?"Эмоции":Mood.values()[selected].title,x,y+10,0xff000000|accent);
  long ms=(AccessoryWorld.manualUntil-now)/1000000L;
  g.drawCenteredString(font,ms>0?"Пауза · "+((ms+99)/100)/10.+" с":"Выбор — отпусти или нажми ЛКМ   ·   Esc — отмена",x,y+r+7,0xffd8eaf5);
 }
 private void icon(GuiGraphics g,int i,int x,int y,int d){
  g.blit(Identifier.parse("bridge_appearance:textures/gui/wardrobe/emotion"+i+".png"),x-d,y-d,x+d,y+d,0f,1f,0f,1f);
 }
}

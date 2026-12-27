package dev.expertbridge.appearance.client;

import com.mojang.math.Axis;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.client.ClientSceneExtensions;
import dev.expertbridge.appearance.common.InscriptionEvent;
import dev.expertbridge.appearance.common.InscriptionEvent.*;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.world.*;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.AABB;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;
import static org.lwjgl.glfw.GLFW.*;

final class InscriptionWorld {
 private static final Minecraft mc=Minecraft.getInstance();
 private static final boolean QA=Boolean.getBoolean("expertbridge.appearance.qa");
 private static final Map<UUID,Node> signs=new LinkedHashMap<>();
 private static final int[] keys={GLFW_KEY_UP,GLFW_KEY_DOWN,GLFW_KEY_LEFT,GLFW_KEY_RIGHT,GLFW_KEY_ENTER,GLFW_KEY_BACKSPACE,GLFW_KEY_INSERT,GLFW_KEY_HOME};
 private static final boolean[] pressed=new boolean[keys.length];
 private static final FontDescription THIN=new FontDescription.Resource(Identifier.withDefaultNamespace("uniform"));
 private static Object level;
 private static boolean ready;
 private static Frustum frustum;
 private static long serial,report,step;
 private static UUID session;
 private static Map<String,UiDocument.Node> cachedPanel;
 private static Layout sample;
 private record Payload(byte[] bytes) implements CustomPacketPayload{
  static final Type<Payload> TYPE=new Type<>(Identifier.parse(InscriptionEvent.CHANNEL));
  static final StreamCodec<RegistryFriendlyByteBuf,Payload> CODEC=new StreamCodec<>(){
   public Payload decode(RegistryFriendlyByteBuf buf){
    int n=buf.readableBytes();if(n>InscriptionEvent.MAX_BYTES)throw new IllegalArgumentException("Inscription size");
    byte[] data=new byte[n];buf.readBytes(data);return new Payload(data);
   }
   public void encode(RegistryFriendlyByteBuf buf,Payload p){buf.writeBytes(p.bytes);}
  };
  @Override public Type<Payload> type(){return TYPE;}
 }
 static void init(){
  PayloadTypeRegistry.playC2S().register(Payload.TYPE,Payload.CODEC);
  PayloadTypeRegistry.playS2C().register(Payload.TYPE,Payload.CODEC);
  ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE,(packet,ctx)->{
   if(!AppearanceClient.active()||mc.player==null||!ClientPlayNetworking.canSend(Payload.TYPE))return;
   try{accept(InscriptionEvent.decode(packet.bytes()));}
   catch(IllegalArgumentException ex){com.mojang.logging.LogUtils.getLogger().warn("Inscription rejected");}
  });
  WorldRenderEvents.END_EXTRACTION.register(c->frustum=c.frustum());
  WorldRenderEvents.BEFORE_ENTITIES.register(InscriptionWorld::render);
 }
 static void clear(){
  signs.clear();level=null;session=null;frustum=null;serial=step=0;ready=false;Arrays.fill(pressed,false);
  cachedPanel=null;sample=null;
 }
 private static void accept(InscriptionEvent e){
  if(mc.level==null||e.serial()<=serial)return;
  if(level!=mc.level){clear();level=mc.level;}
  serial=e.serial();
  if(e.mode()==Mode.REMOVE){signs.remove(e.id());if(e.id().equals(session))session=null;}
  else if(signs.size()<132||signs.containsKey(e.id())){
   var old=signs.get(e.id());
   var layout=old!=null&&old.layout.art.equals(e.art())&&e.mode()==old.event.mode()?old.layout:new Layout(e.art(),e.mode(),true);
   signs.put(e.id(),new Node(e,layout));
   if(e.mode()!=Mode.SHOW&&!e.id().equals(session)){session=e.id();step=0;}
  }
  if(QA)System.out.println("INSCRIPTION_EVENT "+e.mode()+" id="+e.id()+" active="+signs.size());
 }
 static void tick(){
  if(mc.level!=level){clear();level=mc.level;}
  if(mc.player==null||mc.level==null||!ClientSceneExtensions.connected()){
   if(ready||!signs.isEmpty())clear();
   return;
  }
  if(!ClientPlayNetworking.canSend(Payload.TYPE)){if(ready)clear();return;}
  if(!ready){ClientPlayNetworking.send(new Payload(new byte[]{InscriptionEvent.VERSION}));ready=true;}
  if(session==null)return;
  for(int i=0;i<keys.length;i++){
   boolean down=glfwGetKey(mc.getWindow().handle(),keys[i])==GLFW_PRESS;
   if(down&&!pressed[i]&&session!=null&&mc.screen==null)
    ClientPlayNetworking.send(new Payload(new Input(session,++step,i+1).encode()));
   pressed[i]=down;
  }
 }
 private record Node(InscriptionEvent event,Layout layout,AABB bounds){
  Node(InscriptionEvent e,Layout layout){this(e,layout,new AABB(e.x()-e.art().span()*.5,e.y()-e.art().tall()*.5,e.z()-e.art().span()*.5,e.x()+e.art().span()*.5,e.y()+e.art().tall()*.5,e.z()+e.art().span()*.5).inflate(.08));}
 }
 private record Line(FormattedCharSequence text,int width,FormattedCharSequence simple){}
 private static final class Layout{
  final Art art;
  final List<Line> lines=new ArrayList<>();
  final int maxWidth,leading,pixels;
  final double scale,w,h;
  final Mesh trim=new Mesh(),detail=new Mesh();
  Layout(Art art,Mode mode,boolean world){
   this.art=art;
   int wide=1;
   for(int j=0;j<art.lines().size();j++){
    String text=art.lines().get(j);
    if(art.symbol()!=0&&j==0){
     var glyph=InscriptionEvent.SYMBOLS.get(art.symbol());
     text=glyph+"  "+text+"  "+glyph;
    }
    var result=Component.empty();var flat=Component.empty();
    for(int i=0;i<text.length();i++){
     var glyph=Component.literal(text.substring(i,i+1)).withStyle(style->style.withBold(art.font()==1).withFont(art.font()==2?THIN:FontDescription.DEFAULT));
     flat.append(glyph.copy());
     result.append(glyph.withColor(art.rgb(i/(double)max(1,text.length()-1))));
    }
    var seq=result.getVisualOrderText();
    int width=mc.font.width(seq);wide=max(wide,width);lines.add(new Line(seq,width,flat.getVisualOrderText()));
   }
   maxWidth=wide;leading=11+art.gap()*2;pixels=9+(lines.size()-1)*leading;
   scale=min(min(art.span()*.84/maxWidth,art.tall()*.74/pixels),art.tall()*.046);
   w=min(art.span()*.47,max(.25*art.span(),maxWidth*scale*.5+.065*art.span()));
   h=min(art.tall()*.40,max(.178*art.tall(),pixels*scale*.5+.068*art.tall()));
   if(!world)return;
   trim.compact=detail.compact=true;
   int left=0xff000000|art.rgb(0),right=0xff000000|art.rgb(1);
   if(mode!=Mode.SHOW)left=right=mode==Mode.INVALID?0xffff6558:0xff57f3c0;
   if(art.frame()==0&&mode==Mode.SHOW)return;
   double r=min(min(w,h)*.24,.088),t=min(r*.15,.012);
   int bg=mode==Mode.SHOW?0xff152338:0xff1a2539;
   // The plaque sits behind the glyph plane. A bevel leaves open corners at full depth.
   trim.box(v(0,0,-.041),v(w-r,h,.012),ZERO,bg);
   trim.box(v(w-r*.5,0,-.041),v(r*.5,h-r,.012),ZERO,bg);
   trim.box(v(-w+r*.5,0,-.041),v(r*.5,h-r,.012),ZERO,bg);
   for(int sign:new int[]{-1,1}){
    int tone=sign<0?left:right;
    trim.box(v(sign*w,0,-.024),v(t,h-r,t),ZERO,tone);
    trim.box(v(0,sign*h,-.024),v(w-r,t,t),ZERO,tone);
    for(int sy:new int[]{-1,1}){
     var corner=v(sign*(w-r*.5),sy*(h-r*.5),-.024);
     trim.box(corner,v(r*.73,t,t),v(0,0,-sign*sy*PI*.25),tone);
     if(art.frame()==2){
      detail.box(corner.add(v(0,0,.013)),v(t*2.35,t*2.35,t*.7),v(0,0,PI*.25),0xffffedc6);
      detail.box(v(sign*(w-1.92*r),sy*(h-2.8*t),-.011),v(.78*r,t*.55,t*.6),ZERO,tone);
     }
    }
    if(art.frame()==2){
     detail.box(v(0,sign*h,-.01),v(r*.48,r*.48,t),v(0,0,PI*.25),0xff394365);
     detail.box(v(0,sign*h,.002),v(r*.28,r*.28,t),v(0,0,PI*.25),tone);
    }
   }
  }
  int x(Line line){
   return switch(art.align()){case 1->-maxWidth/2;case 2->maxWidth/2-line.width;default->-line.width/2;};
  }
 }
 private static void render(WorldRenderContext ctx){
  if(level==null||level!=mc.level||signs.isEmpty()||!ClientSceneExtensions.connected())return;
  var eye=ctx.worldState().cameraRenderState.pos;var stack=ctx.matrices();var out=ctx.commandQueue();
  long now=System.nanoTime();int visible=0,rows=0,fine=0;
  for(var node:signs.values()){
   var e=node.event;var l=node.layout;var a=l.art;
   double dx=e.x()-eye.x,dy=e.y()-eye.y,dz=e.z()-eye.z,dist2=dx*dx+dy*dy+dz*dz;
   if(dist2>e.range()*e.range()||dist2<.09||frustum!=null&&!frustum.isVisible(node.bounds))continue;
   boolean lod=dist2>324||signs.size()>32&&dist2>144;
   double t=now*1e-9+e.id().hashCode()*.001;
   double yaw=a.face()?atan2(-dx,-dz):PI-toRadians(e.yaw());
   if(!a.face()&&dx*sin(yaw)+dz*cos(yaw)>0)yaw+=PI;
   double floatY=!lod&&a.motion()==1?.026*a.tall()*sin(t*1.7):0;
   float pulse=!lod&&a.motion()==2?(float)(.978+.022*sin(t*2)):1;
   stack.pushPose();stack.translate(dx,dy+floatY,dz);stack.mulPose(Axis.YP.rotation((float)yaw));stack.scale(pulse,pulse,pulse);
   l.trim.submit(stack,out,Timeline.WHITE);
   if(!lod){l.detail.submit(stack,out,Timeline.WHITE);fine++;}
   stack.scale((float)l.scale,(float)-l.scale,(float)l.scale);
   for(int i=0;i<l.lines.size();i++){
    var line=l.lines.get(i);
    out.submitText(stack,l.x(line),i*l.leading-l.pixels*.5f,lod?line.simple:line.text,!lod,Font.DisplayMode.NORMAL,15728880,lod?0xff000000|a.rgb(.5):0xffffffff,0,0);
    rows++;
   }
   stack.popPose();visible++;
  }
  if(QA&&now>report){report=now+1000000000L;System.out.println("INSCRIPTION_COUNTS visible="+visible+" detail="+fine+" lines="+rows+" active="+signs.size());}
 }
 private static Layout preview(Map<String,UiDocument.Node> nodes){
  if(!nodes.containsKey("sign-sample"))
   return new Layout(new Art(List.of("Лунная гавань"),0,2,1,true,0,1,2,1,0,false,3,2),Mode.SHOW,false);
  String format=nodes.get("sign-sample").tooltip();
  var lines=new ArrayList<String>();
  for(int i=0;i<8;i++){
   var line=nodes.get("sign-line-"+i);if(line==null)break;
   var text=line.text();lines.add(text.length()>64?"":text);
  }
  while(!lines.isEmpty()&&lines.getLast().isBlank())lines.removeLast();
  if(lines.isEmpty())lines.add("Твоя надпись");
  int[] a=format.chars().map(c->c-'0').toArray();
  if(a.length!=10)return null;
  try{return new Layout(new Art(lines,a[0],a[1],a[2],a[3]==1,a[4],a[5],a[6],a[7],a[8],a[9]==1,3,2),Mode.SHOW,false);}
  catch(IllegalArgumentException ex){return null;}
 }
 static boolean panel(GuiGraphics g,Map<String,UiDocument.Node> nodes,int x,int y){
  if(!nodes.containsKey("sign-title")){sample=null;cachedPanel=null;return false;}
  boolean editor=nodes.containsKey("sign-sample");
  g.fill(x+151,y+32,x+394,y+256,0xff1e2b3c);
  g.fill(x+403,y+32,x+652,y+(editor?116:256),0xff1e2b3c);
  g.fill(x+151,y+32,x+153,y+256,0xff3d6b7b);
  if(!editor&&!nodes.containsKey("sign-empty"))return true;
  if(cachedPanel!=nodes){cachedPanel=nodes;sample=preview(nodes);}
  var l=sample;if(l==null)return true;
  int cy=y+(editor?74:88),cx=x+527;
  g.fill(cx-123,cy-40,cx+123,cy+40,0xff0f1729);
  double t=System.nanoTime()*1e-9;
  float zoom=(float)min(min(207d/l.maxWidth,58d/l.pixels),1.75)*(.55f+l.art.size()*.15f);
  if(l.art.motion()==2)zoom*=.978f+.022f*(float)sin(t*2);
  if(l.art.motion()==1)cy+=Math.round((float)sin(t*1.7)*2);
  int w=max(65,(int)(l.maxWidth*zoom*.5)+11),h=max(16,(int)(l.pixels*zoom*.5)+6);
  if(l.art.frame()!=0){
   int color=0xff000000|l.art.rgb(0);
   g.fill(cx-w,cy-h,cx+w,cy+h,0xff192a41);
   for(int k:new int[]{-1,1}){
    g.fill(cx-w+4,cy+k*h,cx+w-3,cy+k*h+1,color);
    g.fill(cx+k*w,cy-h+4,cx+k*w+1,cy+h-3,color);
    if(l.art.frame()==2)for(int j:new int[]{-1,1})g.fill(cx+k*(w-3)-1,cy+j*(h-3)-1,cx+k*(w-3)+2,cy+j*(h-3)+2,0xffffedc6);
    color=0xff000000|l.art.rgb(1);
   }
  }
  g.pose().pushMatrix();g.pose().translate(cx,cy);g.pose().scale(zoom,zoom);
  for(int i=0;i<l.lines.size();i++){
   var line=l.lines.get(i);g.drawString(mc.font,line.text,l.x(line),i*l.leading-l.pixels/2,0xffffffff,false);
  }
  g.pose().popMatrix();return true;
 }
}

package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.UiPreviewGesture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import java.util.*;

/** Local input/view adapter only. Shared avatar provider owns frame evaluation and drawing. */
final class RemotePreviewEditor {
    private final UUID session;
    private final String node;
    private UiPreviewEditor spec;
    private final UiPreviewGesture gesture=new UiPreviewGesture();
    private final Map<String,Double> values=new HashMap<>();
    private UiPreviewEditor.Handle active;
    private double dragInitial;
    private int x,y,width,height;
    private boolean available,disposed;
    private int canvasDivisions,canvasFill,canvasLines;
    void canvasDecor(int divisions,boolean enabled,int active,int inactive,int lines){canvasDivisions=Math.clamp(divisions,1,32);canvasFill=enabled?active:inactive;canvasLines=lines;}
    RemotePreviewEditor(UUID session,String node,UiPreviewEditor spec){this.session=session;this.node=node;this.spec=spec;values.putAll(spec.parameters());gesture.face(spec.facingYaw());}
    void update(UiPreviewEditor next){
        if(spec.equals(next))return;
        cancel();
        if(!spec.profileHash().equals(next.profileHash())||!spec.actor().equals(next.actor()))ClientAvatarPreview.close(session,node);
        if(spec.viewRevision()!=next.viewRevision())gesture.face(next.facingYaw());
        spec=next;values.clear();values.putAll(next.parameters());available=false;
    }
    /** Server document updates are authoritative even when the preview is off-page.
     * Unlike per-frame resolved layout updates, equal specs must discard rejected local drafts. */
    void acceptDocument(UiPreviewEditor next){
        cancel();update(next);values.clear();values.putAll(next.parameters());
    }
    Double draft(String parameter){return values.get(parameter);}
    void draft(String parameter,double value){if(values.containsKey(parameter)&&Double.isFinite(value))values.put(parameter,value);}
    boolean dragging(){return gesture.dragging();}
    private boolean inside(UiPreviewEditor.Rect r,double mx,double my){return width>0&&height>0&&r.contains((mx-x)/width,(my-y)/height);}
    boolean click(double mx,double my,int button){if(spec.bodyView()!=null)return false;
        if(disposed||!available||gesture.dragging())return false;
        for(var handle:spec.handles())if(button==handle.button()&&inside(handle.area(),mx,my)){
            if(gesture.beginHandle(button,handle.parameter(),values.get(handle.parameter()),handle.minimum(),handle.maximum())){
                active=handle;dragInitial=values.get(handle.parameter());move(mx,my,button,0,0);return true;}
        }
        return button==spec.rotateButton()&&inside(spec.viewport(),mx,my)&&gesture.beginRotation(button);
    }
    boolean move(double mx,double my,int button,double dx,double dy){
        if(disposed||!gesture.dragging())return false;
        if(active!=null){var r=active.area();double normalized=active.axis()==UiPreviewEditor.Axis.Y
                ?UiPreviewGesture.normalized(my,y+r.y()*height,r.height()*height)
                :UiPreviewGesture.normalized(mx,x+r.x()*width,r.width()*width);
            gesture.handle(button,normalized);
            if(gesture.dragging())values.put(active.parameter(),active.quantize(gesture.value()));
        }else gesture.rotate(button,dx,dy);
        return true;
    }
    Optional<String> release(double mx,double my,int button){
        if(disposed||!gesture.dragging())return Optional.empty();
        if(active!=null)move(mx,my,button,0,0);
        var commit=gesture.release(button);
        if(gesture.dragging())return Optional.empty();
        var handle=active;active=null;
        return commit.map(c->c.parameter()+"="+Double.toString(handle.quantize(c.value())));
    }
    void cancel(){gesture.cancel();if(active!=null)values.put(active.parameter(),dragInitial);active=null;}
    void reset(){cancel();values.clear();values.putAll(spec.parameters());}
    void clear(){cancel();gesture.dispose();disposed=true;values.clear();ClientAvatarPreview.close(session,node);}
    void render(GuiGraphics g,int x,int y,int width,int height,long now,boolean enabled){
        if(disposed)return;
        if(this.x!=x||this.y!=y||this.width!=width||this.height!=height)cancel();
        this.x=x;this.y=y;this.width=width;this.height=height;
        if(!enabled)cancel();
        var mc=Minecraft.getInstance();
        if(mc.level==null){available=false;cancel();return;}
        double ticks=mc.level.getGameTime()+mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var view=gesture.sample(ticks);
        if(spec.bodyView()!=null){var b=spec.bodyView();var area=spec.viewport();double vx=x+area.x()*width,vy=y+area.y()*height,vw=area.width()*width,vh=area.height()*height;int mx=(int)(mc.mouseHandler.xpos()*mc.getWindow().getGuiScaledWidth()/mc.getWindow().getScreenWidth()),my=(int)(mc.mouseHandler.ypos()*mc.getWindow().getGuiScaledHeight()/mc.getWindow().getScreenHeight());view=dev.expertbridge.core.UiBodyPreview.view((float)(vx+vw*b.anchorX()+b.pointerOffsetX()-mx),(float)(vy+vh*b.anchorY()+b.pointerOffsetY()-my));}

        Optional<ClientAvatarPreview.Frame> frame;
        try{frame=ClientAvatarPreview.evaluate(new ClientAvatarPreview.Request(session,node,spec.actor(),spec.profileHash(),values,view,ticks,spec.bodyView()));}
        catch(RuntimeException unavailable){frame=Optional.empty();}
        var r=spec.viewport();
        int vx=x+(int)(r.x()*width),vy=y+(int)(r.y()*height),vw=Math.max(1,(int)(r.width()*width)),vh=Math.max(1,(int)(r.height()*height));
        if(spec.bodyView()==null)g.fill(vx,vy,vx+vw,vy+vh,1882200620);
        available=false;
        if(frame.isPresent())try{available=ClientAvatarPreview.render(g,frame.get(),vx,vy,vw,vh);}catch(RuntimeException unavailable){}
        if(!available){cancel();g.drawWordWrap(mc.font,Component.literal("Preview unavailable"),vx+4,vy+4,Math.max(1,vw-8),0xffffa6a6);return;}
        if(spec.canvas()!=null){var c=spec.canvas();r=c.area();int ax=x+(int)(r.x()*width),ay=y+(int)(r.y()*height),w=Math.max(1,(int)(r.width()*width)),h=Math.max(1,(int)(r.height()*height));
            for(int row=0;row<c.divisions();row++)for(int col=0;col<c.divisions();col++)
                g.fill(ax+col*w/c.divisions(),ay+row*h/c.divisions(),ax+(col+1)*w/c.divisions(),ay+(row+1)*h/c.divisions(),(row+col&1)==0?-13228492:-11321267);
            g.blit(frame.get().snapshot().skin(),ax,ay,ax+w,ay+h,(float)c.u(),(float)(c.u()+c.width()),(float)c.v(),(float)(c.v()+c.height()));
            int axis=ay;
            for(var handle:spec.handles())if(handle.axis()==UiPreviewEditor.Axis.Y&&handle.area().equals(c.area())){
                axis=ay+Math.round((float)(values.get(handle.parameter())-handle.minimum())*h/(float)(handle.maximum()-handle.minimum()));break;}
            if(canvasDivisions>0)g.fill(ax,axis,ax+w,ay+h,canvasFill);
            for(int i=0;i<=c.divisions();i++){g.fill(ax+i*w/c.divisions(),ay,ax+i*w/c.divisions()+1,ay+h,1161838664);g.fill(ax,ay+i*h/c.divisions(),ax+w,ay+i*h/c.divisions()+1,1161838664);}
            if(canvasDivisions>0)for(int strand=1;strand<canvasDivisions;strand++){int px=ax+Math.round((float)(strand*w)/canvasDivisions);g.fill(px,axis,px+1,ay+h,canvasLines);}
        }
        for(var handle:spec.handles()){
            r=handle.area();int ax=x+(int)(r.x()*width),ay=y+(int)(r.y()*height),w=(int)(r.width()*width),h=(int)(r.height()*height);
            double fraction=(values.get(handle.parameter())-handle.minimum())/(handle.maximum()-handle.minimum());
            if(handle.axis()==UiPreviewEditor.Axis.Y){int line=ay+(int)Math.round(fraction*h);g.fill(ax-3,line-1,ax+w+3,line+1,-15299);g.fill(ax-4,line-3,ax-1,line+3,-15299);g.fill(ax+w+1,line-3,ax+w+4,line+3,-15299);}
            else{int line=ax+(int)Math.round(fraction*w);g.fill(line-1,ay-3,line+1,ay+h+3,-15299);}
        }
        if(spec.canvas()!=null&&canvasDivisions>0){var a=spec.canvas().area();int bx=x+(int)(a.x()*width)-1,by=y+(int)(a.y()*height)-1,bw=(int)(a.width()*width)+2,bh=(int)(a.height()*height)+2;g.fill(bx,by,bx+bw,by+1,-2383732);g.fill(bx,by+bh-1,bx+bw,by+bh,-2383732);g.fill(bx,by,bx+1,by+bh,-2383732);g.fill(bx+bw-1,by,bx+bw,by+bh,-2383732);}
    }
}

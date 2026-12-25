package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.PlayerImprint;
import dev.expertbridge.api.UiEntityPreview;
import dev.expertbridge.api.UiPresentation;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.DisplayEntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Optional local-mod extension of Bridge's existing imprint and picture-in-picture paths.
 * No executable network content. A consumer owns its definitions, timeline and lifetime.
 * Call all methods on the Minecraft client thread.
 */
public final class ClientSceneExtensions {
    public interface Renderer {
        void submit(PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera);
    }
    public record Imprint(UUID anchor, PlayerSkin skin, PlayerImprint clip, float yaw) {}
    public record Preview(UUID window, String node, UiEntityPreview actor, GuiGraphics graphics,
                          int x, int y, int width, int height, int mouseX, int mouseY,
                          long now, UiPresentation style) {
        public boolean contains(double mx,double my) { return mx>=x&&mx<x+width&&my>=y&&my<y+height; }
        /** Submit the same renderer used in the world, through Minecraft's native clipped 3D PIP. */
        public void render(Renderer renderer,float scale,float centerY,float yaw,float pitch) {
            Objects.requireNonNull(renderer);
            if(!Float.isFinite(scale)||scale<=0||scale>1024||!Float.isFinite(centerY)||!Float.isFinite(yaw)||!Float.isFinite(pitch))throw new IllegalArgumentException("Scene camera");
            var state=new ItemDisplayEntityRenderState();
            state.entityType=EntityType.ITEM_DISPLAY;state.lightCoords=15728880;
            state.boundingBoxWidth=4;state.boundingBoxHeight=4;
            pending.put(state,renderer);
            var orientation=new Quaternionf().rotationZ((float)Math.PI).rotateX(pitch).rotateY(yaw);
            submitEntity(graphics,state,scale,new Vector3f(0,centerY,0),
                    orientation,new Quaternionf(),x,y,x+width,y+height);
        }
    }
    /** PIP coordinates are viewport coordinates: vanilla does not apply GuiGraphics.pose().
     * Bridge windows may be scaled down or up. Transform the rectangle and scale exactly once. */
    static void submitEntity(GuiGraphics graphics,net.minecraft.client.renderer.entity.state.EntityRenderState state,
                             float scale,Vector3f translation,Quaternionf rotation,Quaternionf camera,
                             int x1,int y1,int x2,int y2) {
        var matrix=graphics.pose();
        float sx=matrix.m00(),sy=matrix.m11();
        // Bridge window transforms are uniform, positive, axis-aligned scales.
        if(sx<=0||sy<=0||Math.abs(matrix.m01())>.0001f||Math.abs(matrix.m10())>.0001f)return;
        int left=Math.round(x1*sx+matrix.m20()),top=Math.round(y1*sy+matrix.m21());
        int right=Math.round(x2*sx+matrix.m20()),bottom=Math.round(y2*sy+matrix.m21());
        if(right<=left||bottom<=top)return;
        graphics.submitEntityRenderState(state,scale*Math.min(sx,sy),translation,rotation,camera,left,top,right,bottom);
    }
    public interface Extension {
        /** Return null when this imprint isn't owned by this extension. */
        default Renderer world(Imprint imprint){return null;}
        default boolean preview(Preview preview){return false;}
        default boolean drag(UUID window,double x,double y,int button,double dx,double dy){return false;}
        default boolean scroll(UUID window,double x,double y,double delta){return false;}
        default void close(UUID window){}
        default void disconnect(){}
    }
    private static final Map<String,Extension> extensions=new LinkedHashMap<>();
    private static final Map<DisplayEntityRenderState,Renderer> pending=new WeakHashMap<>();
    private ClientSceneExtensions(){}
    public static AutoCloseable register(String namespace,Extension extension){
        Objects.requireNonNull(extension);
        if(namespace==null||!namespace.matches("[a-z0-9_.-]{1,64}")||extensions.size()>=64||extensions.putIfAbsent(namespace,extension)!=null)
            throw new IllegalArgumentException("Scene extension namespace");
        return ()->extensions.remove(namespace,extension);
    }
    /** Logical world-anchor UUID from Bridge's current negotiated session. */
    public static UUID anchor(UUID logical){
        return UUID.nameUUIDFromBytes(("expertbridge/world-local/"+ClientBridge.epoch()+"/"+logical)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    public static boolean connected(){return ClientBridge.active();}
    private static Extension extension(String template){
        int split=template.indexOf(':');return split<1?null:extensions.get(template.substring(0,split));
    }
    static void capture(DisplayEntityRenderState state,Imprint imprint){
        pending.remove(state);
        for(Extension e:List.copyOf(extensions.values()))try{
            Renderer r=e.world(imprint);if(r!=null){pending.put(state,r);break;}
        }catch(RuntimeException ex){warn(ex);}
    }
    static void clear(DisplayEntityRenderState state){pending.remove(state);}
    static boolean submit(DisplayEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){
        Renderer renderer=pending.remove(state);if(renderer==null)return false;
        poses.pushPose();
        try{renderer.submit(poses,collector,camera);return true;}
        catch(RuntimeException ex){warn(ex);return false;}
        finally{poses.popPose();}
    }
    static boolean preview(String template,Preview preview){
        var e=extension(template);if(e==null)return false;
        try{return e.preview(preview);}catch(RuntimeException ex){warn(ex);return false;}
    }
    static boolean drag(String template,UUID window,double x,double y,int button,double dx,double dy){
        var e=extension(template);if(e==null)return false;
        try{return e.drag(window,x,y,button,dx,dy);}catch(RuntimeException ex){warn(ex);return false;}
    }
    static boolean scroll(String template,UUID window,double x,double y,double delta){
        var e=extension(template);if(e==null)return false;
        try{return e.scroll(window,x,y,delta);}catch(RuntimeException ex){warn(ex);return false;}
    }
    static void close(String template,UUID window){
        var e=extension(template);if(e!=null)try{e.close(window);}catch(RuntimeException ex){warn(ex);}
    }
    static void disconnect(){
        pending.clear();for(var e:List.copyOf(extensions.values()))try{e.disconnect();}catch(RuntimeException ex){warn(ex);}
    }
    private static long lastWarning;
    private static void warn(RuntimeException ex){
        long now=System.nanoTime();if(now-lastWarning>5_000_000_000L){lastWarning=now;com.mojang.logging.LogUtils.getLogger().warn("Bridge scene extension failed",ex);}
    }
}
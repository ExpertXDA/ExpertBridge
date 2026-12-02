package dev.expertbridge.client;

import dev.expertbridge.core.UiPreviewGesture;
import dev.expertbridge.api.UiPreviewEditor;
import net.minecraft.client.gui.GuiGraphics;
import java.util.*;

/** Explicit shared-avatar preview boundary. Absence is unavailable, never a substitute model. */
public final class ClientAvatarPreview {
    private ClientAvatarPreview() {}
    public record Request(UUID session,String node,Optional<UUID> actor,String profileHash,
            Map<String,Double> parameters,UiPreviewGesture.View view,double ticks,UiPreviewEditor.BodyView bodyView) {
        public Request(UUID s,String n,Optional<UUID> a,String h,Map<String,Double> p,UiPreviewGesture.View v,double t){this(s,n,a,h,p,v,t,null);}
        public Request {Objects.requireNonNull(session);Objects.requireNonNull(node);Objects.requireNonNull(actor);
            Objects.requireNonNull(profileHash);Objects.requireNonNull(view);parameters=Map.copyOf(parameters);
            if(!Double.isFinite(ticks))throw new IllegalArgumentException("Preview time");}
    }
    public record Armor(ClientAvatarEquipment.ArmorPose pose,ClientAvatarEquipment.Equipment equipment,org.joml.Matrix4f transform){public Armor{transform=new org.joml.Matrix4f(transform);}@Override public org.joml.Matrix4f transform(){return new org.joml.Matrix4f(transform);}}
    public record Frame(AvatarFrameSnapshot snapshot,boolean headOnly,UiPreviewEditor.BodyView bodyView,Armor armor,net.minecraft.client.renderer.entity.state.AvatarRenderState nativeState,float displayPitch) {
        public Frame(AvatarFrameSnapshot s,boolean h,UiPreviewEditor.BodyView b,Armor a,net.minecraft.client.renderer.entity.state.AvatarRenderState n){this(s,h,b,a,n,n==null?0:n.xRot);}
        public Frame(AvatarFrameSnapshot s,boolean h,UiPreviewEditor.BodyView b,Armor a){this(s,h,b,a,null);}
        public Frame(AvatarFrameSnapshot s,boolean headOnly,UiPreviewEditor.BodyView body){this(s,headOnly,body,null);}
        public Frame(AvatarFrameSnapshot s,boolean headOnly){this(s,headOnly,null,null);}
        public Frame {Objects.requireNonNull(snapshot);}
    }
    public interface Provider {
        Optional<Frame> evaluate(Request request);
        boolean render(GuiGraphics graphics,Frame frame,int x,int y,int width,int height);
        default void close(UUID session,String node) {}
    }
    private static net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer equipmentRenderer;
    public static void equipmentRenderer(net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer renderer){equipmentRenderer=renderer;}
    public static void submitArmor(Armor armor,AvatarFrameSnapshot frame,com.mojang.blaze3d.vertex.PoseStack poses,net.minecraft.client.renderer.SubmitNodeCollector collector){if(armor==null||equipmentRenderer==null)return;poses.pushPose();try{poses.mulPose(armor.transform());ClientAvatarEquipment.submit(equipmentRenderer,poses,collector,armor.pose(),armor.equipment(),ClientAvatarEquipment.Mode.FULL,frame.skin(),frame.light(),0);}finally{poses.popPose();}}
    private static Provider provider;
    public static void installNative(){if(provider==null)install(new NativeAvatarPreviewProvider());}
    public static void install(Provider next) {provider=Objects.requireNonNull(next);}
    public static Optional<Frame> evaluate(Request request) {
        return provider==null?Optional.empty():provider.evaluate(request);
    }
    public static boolean render(GuiGraphics graphics,Frame frame,int x,int y,int width,int height) {
        return provider!=null&&provider.render(graphics,frame,x,y,width,height);
    }
    public static void close(UUID session,String node){if(provider!=null)provider.close(session,node);}
    public static boolean installed(){return provider!=null;}
}

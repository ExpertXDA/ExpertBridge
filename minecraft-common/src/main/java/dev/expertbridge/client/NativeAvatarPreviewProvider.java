package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Quaternionf;
import java.util.*;

/** Isolated native recipe preview; shared model evaluator and frozen submission, no world binding. */
public final class NativeAvatarPreviewProvider implements ClientAvatarPreview.Provider {
    private record Key(UUID session,String node){}
    private static final class Local {
        final String hash;final UUID actor;final boolean slim;
        final ImportedHumanoidProfile model;
        final AvatarPreviewDynamics dynamics=new AvatarPreviewDynamics();
        final BodyPhysics physics=new BodyPhysics();int tick=Integer.MIN_VALUE;
        ClientAvatarPreview.Request request;ClientAvatarPreview.Frame frame;
        Local(String hash,UUID actor,boolean slim){this.hash=hash;this.actor=actor;this.slim=slim;model=ImportedHumanoidProfile.create(slim);}
    }
    private final Map<Key,Local> locals=new LinkedHashMap<>();
    @Override public Optional<ClientAvatarPreview.Frame> evaluate(ClientAvatarPreview.Request request){
        var client=Minecraft.getInstance();
        if(client.level==null||client.player==null)return Optional.empty();
        var entity=request.actor().isEmpty()?client.player:client.level.getEntity(request.actor().get());
        if(!(entity instanceof AbstractClientPlayer actor))return Optional.empty();
        var profile=ClientAvatars.profile(request.profileHash());
        if(profile==null||profile.humanoid()==null||!ClientAvatars.pinPreview(request.session(),request.node(),request.profileHash()))return Optional.empty();
        var settings=new EnumMap<Avatars.Parameter,Double>(Avatars.Parameter.class);settings.putAll(profile.humanoid().parameters());
        for(var entry:request.parameters().entrySet()){
            Avatars.Parameter parameter;
            try{parameter=Avatars.Parameter.byKey(entry.getKey());parameter.validate(entry.getValue());}
            catch(IllegalArgumentException invalid){return Optional.empty();}
            settings.put(parameter,entry.getValue());
        }
        var base=profile.humanoid();var recipe=new Avatars.HumanoidRecipe(settings,base.rootAnchor(),base.volumeMask(),base.volumePixels(),base.volumeScale());
        var skin=actor.getSkin();int arms=request.bodyView()!=null?request.bodyView().arms():(int)recipe.value(Avatars.Parameter.ARM_STYLE);boolean slim=dev.expertbridge.api.AvatarArmStyle.slim(arms,skin.model()==PlayerModelType.SLIM);
        var key=new Key(request.session(),request.node());Local local=locals.get(key);
        if(local==null||!local.hash.equals(request.profileHash())||!local.actor.equals(actor.getUUID())||local.slim!=slim){
            if(local==null&&locals.size()>=16){var expired=locals.keySet().iterator().next();locals.remove(expired);ClientAvatars.unpinPreview(expired.session(),expired.node());}
            locals.put(key,local=new Local(request.profileHash(),actor.getUUID(),slim));
        }
        if(request.equals(local.request))return Optional.ofNullable(local.frame);
        var view=request.view();
        var dynamics=local.dynamics.sample(request.ticks(),view.yaw(),view.pitch(),(float)recipe.value(Avatars.Parameter.HAIR_MOTION),(float)recipe.value(Avatars.Parameter.HAIR_DAMPING));
        boolean hair=recipe.enabled(Avatars.Parameter.HAIR_ENABLED);
        if(request.bodyView()!=null){
            var worldProfile=ClientAvatars.profile(actor.getUUID());
            if(worldProfile!=null&&worldProfile.mode()==Avatars.Mode.REPLACE){
                var renderer=client.getEntityRenderDispatcher().getRenderer(actor);
                var worldState=renderer.createRenderState(actor,1);
                if(!(worldState instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState avatar))return Optional.empty();
                var body=ClientAvatarRuntime.previewScene(actor.getUUID(),recipe,slim,local.model,avatar);var root=ClientAvatarRuntime.root(actor.getUUID());if(body==null||root==null)return Optional.empty();
                boolean own=actor==client.player&&client.options.getCameraType().isFirstPerson();
                Matrix4f transform=new Matrix4f().translation((float)(root.worldX()-actor.getX()),(float)(root.worldY()-actor.getY()),(float)(root.worldZ()-actor.getZ())).mul(ClientAvatarRuntime.frame(actor.getUUID()).transform().matrix(AvatarForegroundTransform.Space.WORLD));
                var passes=new ArrayList<AvatarFrameSnapshot.Pass>();passes.add(pass(own?body.firstPersonBody():body.body(),transform,AvatarFrameSnapshot.Material.SKIN_TRANSLUCENT));if(!own)passes.add(pass(body.hair(),transform,AvatarFrameSnapshot.Material.SKIN_CUTOUT_CULLED));
                var snapshot=new AvatarFrameSnapshot(skin.body().texturePath(),passes,15728880,OverlayTexture.NO_OVERLAY);
                var armor=new ClientAvatarEquipment.ArmorPose(body.pose(),body.hidden(),body.rightBreast(),body.leftBreast(),true);if(own)armor=new ClientAvatarFirstPerson.Mask(ClientAvatarFirstPerson.View.BODY,body.hidden()).apply(armor);
                local.request=request;local.frame=new ClientAvatarPreview.Frame(snapshot,false,request.bodyView(),new ClientAvatarPreview.Armor(armor,new ClientAvatarEquipment.Equipment(avatar,dev.expertbridge.api.AvatarEquipmentLighting.enabled(worldProfile)),transform),null,view.pitch());return Optional.of(local.frame);
            }
            float partial=(float)(request.ticks()-Math.floor(request.ticks()));
            var state=ClientNativeAppearance.capture(actor,1);
            state.bodyRot=180+view.yaw();state.yRot=view.yaw();state.xRot=view.pitch();state.lightCoords=15728880;state.shadowRadius=0;state.shadowPieces.clear();state.nameTag=null;state.outlineColor=0;
            if(arms!=0)state.skin=new net.minecraft.world.entity.player.PlayerSkin(skin.body(),skin.cape(),skin.elytra(),slim?PlayerModelType.SLIM:PlayerModelType.WIDE,skin.secure());
            var additive=new Avatars.Profile(profile.id(),Avatars.Mode.NATIVE_APPEARANCE,Set.of(),List.of(),recipe);
            ClientNativeAppearance.preview(state,UUID.nameUUIDFromBytes((request.session()+":"+request.node()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),additive,actor.tickCount+1D,180+view.yaw()*2,actor.getId(),actor.getX(),actor.getY(),actor.getZ(),actor.getDeltaMovement().horizontalDistance());
            var snapshot=new AvatarFrameSnapshot(skin.body().texturePath(),List.of(),15728880,OverlayTexture.NO_OVERLAY);
            local.request=request;local.frame=new ClientAvatarPreview.Frame(snapshot,false,request.bodyView(),null,state);return Optional.of(local.frame);
        }
        var meshes=local.model.evaluatePreviewHead(AvatarRecipeInputs.settings(recipe,slim),hair?dynamics:null,
                hair?AvatarRecipeInputs.hair(recipe):null,15728880,OverlayTexture.NO_OVERLAY,(float)(request.ticks()-Math.floor(request.ticks())));
        // Original display order: scale(s,s,-s), yaw, pitch, translate(0,.25,0).
        // PIP owns scale; bake only this camera-local pose into the immutable frame.
        Matrix4f pose=new Matrix4f().rotateY((float)Math.toRadians(view.yaw())).rotateX((float)Math.toRadians(view.pitch()))
                .rotateZ((float)Math.toRadians(view.roll())).translate(0,.25F,0);
        var passes=List.of(pass(meshes.head(),pose,AvatarFrameSnapshot.Material.SKIN_SOLID),
                pass(meshes.hair(),pose,AvatarFrameSnapshot.Material.SKIN_CUTOUT_CULLED));
        var snapshot=new AvatarFrameSnapshot(skin.body().texturePath(),passes,15728880,OverlayTexture.NO_OVERLAY);
        local.request=request;local.frame=new ClientAvatarPreview.Frame(snapshot,true);return Optional.of(local.frame);
    }
    private static AvatarFrameSnapshot.Pass pass(MeshBuffer mesh,Matrix4f pose,AvatarFrameSnapshot.Material material){
        var vertices=new ArrayList<AvatarFrameSnapshot.Vertex>();var normal=new Matrix3f(pose).invert().transpose();
        for(var v:mesh.vertices()){
            Vector3f p=pose.transformPosition(new Vector3f(v.x(),v.y(),v.z()));
            Vector3f n=normal.transform(new Vector3f(v.nx(),v.ny(),v.nz())).normalize();
            vertices.add(new AvatarFrameSnapshot.Vertex(p.x,p.y,p.z,v.u(),v.v(),n.x,n.y,n.z,v.argb()));
        }
        return new AvatarFrameSnapshot.Pass(vertices,material);
    }
    @Override public boolean render(GuiGraphics g,ClientAvatarPreview.Frame frame,int x,int y,int width,int height){
        if(width<1||height<1)return false;
        if(!frame.headOnly()){
            var view=frame.bodyView();if(view==null)return false;
            float dx=(float)((view.anchorX()-.5)*width/view.scale()),dy=(float)((view.anchorY()-.5)*height/view.scale());
            // Original inventory display uses Z180 then X(atan(cursorY/40)*20); body/head yaw are state inputs.
            float pitch=frame.displayPitch();
            Quaternionf display=new Quaternionf().rotationZ((float)Math.PI).rotateX((float)Math.toRadians(-pitch));
            var rendered=frame.nativeState()==null?new AvatarPreviewRenderState(frame.snapshot(),frame.armor()):frame.nativeState();
            g.submitEntityRenderState(rendered,view.scale(),new Vector3f(dx,dy,0),display,new Quaternionf().rotationX((float)Math.toRadians(-pitch)),x,y,x+width,y+height);return true;
        }
        var state=new AvatarPreviewRenderState(frame.snapshot());
        g.submitEntityRenderState(state,Math.min(width,height)*1.52F,new Vector3f(),new Quaternionf(),new Quaternionf(),x,y,x+width,y+height);
        return true;
    }
    @Override public void close(UUID session,String node){locals.remove(new Key(session,node));ClientAvatars.unpinPreview(session,node);}
}

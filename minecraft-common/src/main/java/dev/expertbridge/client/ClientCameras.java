package dev.expertbridge.client;
import dev.expertbridge.api.Cameras;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Render-only camera: vanilla setup runs first each frame, so clearing restores it without mutating player/options. */
public final class ClientCameras {
    private static CameraWire.Set session;
    private static long expires,sequence;
    private static final CameraNameplateFrame nameplateFrame=new CameraNameplateFrame();
    public static void beginCameraSetup(){nameplateFrame.clear();}
    public static void appliedCameraFrame(){if(session!=null)nameplateFrame.applied(session.session(),session.revision());}
    /** Pure render readiness: receiving a lease is not proof it supplied this setup's camera.
     * Retain vanilla hands while a local bone camera is waiting for its initial avatar frame. */
    public static boolean awaitingFirstPersonFrame(){
        var current=session;var mc=Minecraft.getInstance();
        return current!=null&&current.pose().bone()!=null&&mc.player!=null&&mc.level!=null&&mc.level==world
                &&ClientBridge.active()&&current.epoch()==ClientBridge.epoch()&&ClientBridge.now()<expires
                &&mc.options.getCameraType().isFirstPerson()&&localActor(current.pose().actor())
                &&!nameplateFrame.matches(current.session(),current.revision());
    }
    /** Called only with the final renderer-owned facing snapshot; never changes that shared value. */
    public static org.joml.Quaternionfc nameplateFacing(org.joml.Quaternionfc facing){
        var current=session;
        if(current==null||current.pose().nameplateAlignment()!=Cameras.NameplateAlignment.VIEW_ROLL_ALIGNED)return facing;
        var mc=Minecraft.getInstance();
        if(!mc.options.getCameraType().isFirstPerson()||mc.player==null||mc.level==null||mc.level!=world
                ||!ClientBridge.active()||current.epoch()!=ClientBridge.epoch()||ClientBridge.now()>=expires)return facing;
        // Deliberately do NOT call valid(): it can tick held grants, send input and clear pointer buffers.
        // Authority was checked when this exact revision supplied the current camera setup's frame.
        return nameplateFrame.facing(current.session(),current.revision(),current.pose().nameplateAlignment(),true,facing);
    }
    private static Object world;
    private static double dx,dy;private static boolean localInputOwned;
    private static final CameraViewControl view=new CameraViewControl();
    private static final ClientCameraLocalLook localLook=new ClientCameraLocalLook();
    private static final CameraAdmission admission=new CameraAdmission();
    public record Frame(Vec3 position, Quaternionf rotation, float yaw, float pitch) {}
    public static void reset(){nameplateFrame.clear();if(localInputOwned)discardPointer();localInputOwned=false;localLook.reset();view.reset();world=null;session=null;dx=dy=0;sequence=0;admission.reset();}
    private static void clear(){nameplateFrame.clear();if(localInputOwned)discardPointer();localInputOwned=false;localLook.reset();view.reset();if(session!=null)admission.stop(session.session());session=null;dx=dy=0;sequence=0;}
    public static void receive(byte[] data){
        if(!ClientBridge.active())return;
        try {var m=CameraWire.decode(data);
            if(m instanceof CameraWire.Set s && s.epoch()==ClientBridge.epoch()){
                if(!admission.accept(s.session(),s.revision()))return;
                boolean same=session!=null&&session.session().equals(s.session());
                if(s.pose().localLook()!=null&&(s.capture()||!localActor(s.pose().actor()))||same&&!CameraLocalLookPolicy.same(session.pose(),s.pose())){admission.stop(s.session());if(same)clear();return;}
                if(!same)clear();if(!s.capture()){dx=dy=0;}session=s;world=Minecraft.getInstance().level;expires=ClientBridge.now()+s.leaseMillis();
                if(s.pose().localLook()!=null){localLook.bind(s.session(),s.pose().localLook());}
            }else if(m instanceof CameraWire.Stop s && s.epoch()==ClientBridge.epoch()){admission.stop(s.session());if(session!=null&&s.session().equals(session.session()))clear();}
        }catch(IllegalArgumentException invalid){ }
    }
    /** A leased Bridge camera takes precedence over a cosmetic cutscene. */
    public static boolean hasActiveSession(){return valid();}
    private static boolean valid(){
        var mc=Minecraft.getInstance();
        if(session==null)return false;
        if(!ClientBridge.active()||ClientBridge.now()>=expires||session.epoch()!=ClientBridge.epoch()||mc.player==null||mc.level==null||mc.level!=world){clear();return false;}
        if(session.pose().localLook()!=null&&!localActor(session.pose().actor())){clear();return false;}
        return session.pose().control()==null||switch(session.pose().control().authority()){
            case FREE_TOUCH_HELD -> ClientAvatarFreeTouchInput.cameraAuthorized(session.pose().control().token(),session.pose().actor());
        };
    }
    private static boolean localActor(java.util.UUID actor){var mc=Minecraft.getInstance();var self=mc.player;if(self==null)return false;String name=self.getGameProfile().name();var connection=mc.getConnection();var info=connection==null?null:connection.getPlayerInfoIgnoreCase(name);return PlayerVisualIdentity.matchesLocal(self.getUUID(),name,info==null?null:info.getProfile().id(),actor);}
    private static void discardPointer(){var mouse=(Object)Minecraft.getInstance().mouseHandler;if(mouse instanceof CameraPointerBuffer buffer)buffer.expertbridge$discardCameraPointer();dx=dy=0;}
    /** An output perspective transition retains the bounded offset but cannot replay old-scope raw input. */
    public static void perspectiveChanged(boolean firstPerson){if(localInputOwned&&session!=null&&session.pose().localLook()!=null&&valid()){discardPointer();localInputOwned=localLook.inputActive(firstPerson);}}
    public static boolean thirdPersonOrbitActive(){return valid()&&session.pose().orbit()!=null&&!Minecraft.getInstance().options.getCameraType().isFirstPerson();}
    public static boolean pointer(double x,double y){
        var mc=Minecraft.getInstance();
        if(!valid()||mc.screen!=null||mc.getOverlay()!=null||!mc.isWindowActive()||!mc.mouseHandler.isMouseGrabbed()){localInputOwned=false;return false;}
        if(session.pose().localLook()!=null){boolean consumed=localLook.mouse(mc.options.getCameraType().isFirstPerson(),x,y);localInputOwned=consumed;return consumed;}
        if(!CameraPerspective.active(session.pose(),mc.options.getCameraType().isFirstPerson())||(!session.capture()&&session.pose().orbit()==null&&(session.pose().control()==null||!session.pose().control().suppressLook())))return false;
        if(session.pose().orbit()!=null){view.mouse(session.session(),session.pose().orbit(),mc.options.getCameraType().isFirstPerson(),mc.player.getYRot(),mc.player.getXRot(),x,y);}
        if(session.capture()&&Double.isFinite(x)&&Double.isFinite(y)){dx=Math.clamp(dx+x,-32768,32768);dy=Math.clamp(dy+y,-32768,32768);}return true;
    }
    public static void tick(){
        if(!valid()){dx=dy=0;return;}if(!session.capture()){dx=dy=0;return;}var mc=Minecraft.getInstance();
        if(!CameraPerspective.active(session.pose(),mc.options.getCameraType().isFirstPerson())){dx=dy=0;return;}
        if(mc.screen!=null||mc.getOverlay()!=null||!mc.isWindowActive()||!mc.mouseHandler.isMouseGrabbed()){dx=dy=0;return;}
        if(dx!=0||dy!=0){ClientBridge.send(new Wire.CameraData(CameraWire.encode(new CameraWire.Pointer(session.epoch(),session.session(),++sequence,dx,dy))));dx=dy=0;}
    }
    /** Called after vanilla initial rotation, before native third-person mirror/distance/collision. */
    public static CameraViewControl.Angles thirdPersonAngles(net.minecraft.world.entity.Entity entity,float yaw,float pitch){
        var mc=Minecraft.getInstance();if(!valid()||session.pose().orbit()==null||mc.options.getCameraType().isFirstPerson()||entity!=mc.player)return null;
        return view.angles(session.session(),session.pose().orbit(),yaw,pitch);
    }
    /** Reads the same cached avatar frame used by the camera/body. Never mutates user FOV options. */
    public static float fov(float base,float partial){
        var mc=Minecraft.getInstance();if(!valid()||session.pose().fov()==null||!mc.options.getCameraType().isFirstPerson())return base;
        var id=session.pose().actor();var self=mc.player;String name=self.getGameProfile().name();var connection=mc.getConnection();var info=connection==null?null:connection.getPlayerInfoIgnoreCase(name);
        if(!PlayerVisualIdentity.matchesLocal(self.getUUID(),name,info==null?null:info.getProfile().id(),id))return base;
        if(ClientAvatarRuntime.frame(self.getUUID())==null){NativeBones.begin();NativeBones.camera(self,dev.expertbridge.api.Visuals.Bone.HEAD,partial);}
        var fov=session.pose().fov();return (float)CameraFov.blend(base,fov.minimum(),ClientAvatarRuntime.channels(self.getUUID()).get(fov.weightChannel()));
    }
    public static Frame frame(float alpha){
        if(!valid())return null;
        Cameras.Pose p=session.pose();if(!CameraPerspective.active(p,Minecraft.getInstance().options.getCameraType().isFirstPerson()))return null;if(p.control()!=null&&p.control().firstPersonOnly()&&!Minecraft.getInstance().options.getCameraType().isFirstPerson())return null;if(p.orbit()!=null&&!Minecraft.getInstance().options.getCameraType().isFirstPerson())return null;var position=new Vec3(p.x(),p.y(),p.z());
        Quaternionf orientation=CameraTransforms.orientation(p.yaw(),p.pitch(),p.roll());
        if(p.actor()!=null){
            var level=Minecraft.getInstance().level;net.minecraft.world.entity.Entity actor=null;
            for(var e:level.entitiesForRendering())if(e.getUUID().equals(p.actor())){actor=e;break;}
            if(actor==null){
                var mc=Minecraft.getInstance();var self=mc.player;
                if(self!=null){String name=self.getGameProfile().name();var connection=mc.getConnection();
                    var info=connection==null?null:connection.getPlayerInfoIgnoreCase(name);
                    if(PlayerVisualIdentity.matchesLocal(self.getUUID(),name,info==null?null:info.getProfile().id(),p.actor()))actor=self;}
            }
            if(actor==null)return null;
            Quaternionf localRotation;
            Vec3 origin;
            if(p.bone()!=null){NativeBones.begin();var bone=NativeBones.camera(actor,p.bone(),alpha);if(bone==null||actor instanceof net.minecraft.world.entity.LivingEntity living&&ClientAvatars.awaitingInitialFrame(living))return null;
                origin=bone.position();localRotation=new Quaternionf(bone.rotation());
                var off=CameraTransforms.offset(p.x(),p.y(),p.z(),bone.scale(),localRotation);position=origin.add(off.x,off.y,off.z);
            }else{origin=actor.getPosition(alpha);localRotation=CameraTransforms.actorRotation(actor.getViewYRot(alpha));
                var off=CameraTransforms.offset(p.x(),p.y(),p.z(),new Vector3f(1,1,1),localRotation);position=origin.add(off.x,off.y,off.z);}
            orientation=localRotation.mul(p.bone()==null?orientation:CameraTransforms.localOrientation(p.yaw(),p.pitch(),p.roll()));
            if(p.constraints()!=null){position=ClientCameraConstraints.apply(actor,position,p.constraints(),alpha);if(position==null)return null;}
        }
        if(p.localLook()!=null)orientation=localLook.orientation(orientation);
        float yaw=CameraTransforms.yaw(orientation);
        float pitch=CameraTransforms.pitch(orientation);
        return new Frame(position,orientation,yaw,pitch);
    }
}

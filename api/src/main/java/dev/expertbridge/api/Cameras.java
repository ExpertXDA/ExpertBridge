package dev.expertbridge.api;

import java.util.UUID;
import java.util.Objects;
import java.util.function.Consumer;

/** Opt-in gameplay camera. Does not move the player or collect keys/text. Owning server thread only. */
public interface Cameras {
    int LEGACY_VERSION = 4;
    int VERSION = LEGACY_VERSION;
    /** Explicit held-grant camera control extension. */
    int CONTROL_VERSION = 5;
    /** Perspective-policy extension; legacy4 and held-control5 remain accepted. */
    int PERSPECTIVE_VERSION = 6;
    int NAMEPLATE_VERSION = 7;
    int ADVERTISED_VERSION = NAMEPLATE_VERSION;
    /** Opt-in applies only while an authored first-person frame is actually used. */
    enum NameplateAlignment { SCREEN_ALIGNED, VIEW_ROLL_ALIGNED }
    /** Camera output scope. FIRST_PERSON_ONLY leaves third-person camera native; input is also native unless an explicit LocalLook independently opts in. */
    enum Perspective { ALL, FIRST_PERSON_ONLY }
    enum Authority { FREE_TOUCH_HELD }
    /** Explicit local-view authority, independently gated by the current input grant.
     * No movement permission, pointer transmission or third-person orbit is implied. */
    record Control(Authority authority,UUID token,boolean firstPersonOnly,boolean suppressLook){
        public Control{Objects.requireNonNull(authority);Objects.requireNonNull(token);}
    }
    /** Authored first-person view with a native third-person orbit. Mouse deltas stay local;
     * pointer network capture is an independent choice. */
    record OrbitSeed(float yaw,float pitch){public OrbitSeed{if(!Float.isFinite(yaw)||Math.abs(yaw)>36000||!Float.isFinite(pitch)||pitch< -90||pitch>90)throw new IllegalArgumentException("Camera orbit seed");}}
    record Orbit(float sensitivity,float minimumPitch,float maximumPitch,OrbitSeed seed){
        public Orbit(float sensitivity,float minimumPitch,float maximumPitch){this(sensitivity,minimumPitch,maximumPitch,null);}
        public Orbit{if(!Float.isFinite(sensitivity)||sensitivity<=0||sensitivity>1||!Float.isFinite(minimumPitch)||!Float.isFinite(maximumPitch)||minimumPitch< -90||maximumPitch>90||minimumPitch>=maximumPitch)throw new IllegalArgumentException("Camera orbit bounds");}
    }
    /** Local bounded view offset, never pointer telemetry or player/entity rotation.
     * Input scope is independent of camera output: ALL may consume local look in F5 while output stays native. */
    record LocalLook(float sensitivity,float minimumYaw,float maximumYaw,float minimumPitch,float maximumPitch,Perspective inputPerspective){
        public LocalLook{
            Objects.requireNonNull(inputPerspective);
            if(!Float.isFinite(sensitivity)||sensitivity<=0||sensitivity>1
                    ||!Float.isFinite(minimumYaw)||!Float.isFinite(maximumYaw)||minimumYaw< -180||maximumYaw>180||minimumYaw>0||maximumYaw<0||minimumYaw>=maximumYaw
                    ||!Float.isFinite(minimumPitch)||!Float.isFinite(maximumPitch)||minimumPitch< -90||maximumPitch>90||minimumPitch>0||maximumPitch<0||minimumPitch>=maximumPitch)
                throw new IllegalArgumentException("Local camera look bounds");
        }
    }
    /** Optional minimum first-person FOV, weighted by an existing evaluated avatar channel. */
    record Fov(float minimum,String weightChannel){
        public Fov{if(!Float.isFinite(minimum)||minimum<1||minimum>170||weightChannel==null||!weightChannel.matches("[a-zA-Z0-9_.-]{1,96}"))throw new IllegalArgumentException("Camera FOV bounds");}
    }
    /** World coordinates when actor is null; otherwise offsets in actor/bone local coordinates.
     * Yaw/pitch/roll are degrees. A bone requires an actor. Lease must be renewed within 30 seconds. */
    record Pose(UUID actor, Visuals.Bone bone, double x, double y, double z,
                float yaw, float pitch, float roll,CameraConstraints constraints,Orbit orbit,Fov fov,Control control,Perspective perspective,LocalLook localLook,NameplateAlignment nameplateAlignment) {
        /** Binary-compatible schema6 canonical constructor. */
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll,CameraConstraints constraints,Orbit orbit,Fov fov,Control control,Perspective perspective,LocalLook localLook){this(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,perspective,localLook,NameplateAlignment.SCREEN_ALIGNED);}
        public Pose withNameplateAlignment(NameplateAlignment alignment){return new Pose(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,perspective,localLook,alignment);}
        /** Binary-compatible scoped canonical constructor (unpublished schema6). */
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll,CameraConstraints constraints,Orbit orbit,Fov fov,Control control,Perspective perspective){this(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,perspective,null);}
        /** Binary-compatible pre-scope canonical constructor. */
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll,CameraConstraints constraints,Orbit orbit,Fov fov,Control control){this(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,Perspective.ALL);}
        public Pose withPerspective(Perspective scope){return new Pose(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,scope,localLook,nameplateAlignment);}
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll,CameraConstraints constraints,Orbit orbit,Fov fov){this(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,null);}
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll,CameraConstraints constraints,Orbit orbit){this(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,null);}
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll,CameraConstraints constraints){this(actor,bone,x,y,z,yaw,pitch,roll,constraints,null);}
        public Pose(UUID actor,Visuals.Bone bone,double x,double y,double z,float yaw,float pitch,float roll){this(actor,bone,x,y,z,yaw,pitch,roll,null);}
        public Pose withLocalLook(LocalLook look){return new Pose(actor,bone,x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,perspective,look,nameplateAlignment);}
        public Pose {
            Objects.requireNonNull(perspective);
            Objects.requireNonNull(nameplateAlignment);
            if(localLook!=null&&(actor==null||perspective!=Perspective.FIRST_PERSON_ONLY||orbit!=null||control!=null))throw new IllegalArgumentException("Local look requires own-actor first-person camera without orbit/control");
            if(perspective==Perspective.FIRST_PERSON_ONLY&&orbit!=null)throw new IllegalArgumentException("Native third-person scope cannot request authored orbit");
            if(control!=null&&(actor==null||orbit!=null))throw new IllegalArgumentException("Controlled camera requires actor and no orbit");
            if (bone != null && actor == null) throw new IllegalArgumentException("Bone requires actor");
            if(fov!=null&&actor==null)throw new IllegalArgumentException("Camera FOV requires actor");
            if(orbit!=null&&actor==null)throw new IllegalArgumentException("Camera orbit requires actor");
            if(constraints!=null&&actor==null)throw new IllegalArgumentException("Camera constraints require actor");
            double limit = actor == null ? 30_000_000 : 64;
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || Math.abs(x)>limit || Math.abs(y)>limit || Math.abs(z)>limit
                || !Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(roll)
                || Math.abs(yaw)>36000 || Math.abs(pitch)>36000 || Math.abs(roll)>36000)
                throw new IllegalArgumentException("Camera pose bounds");
        }
    }
    record Pointer(UUID player, UUID session, long sequence, double dx, double dy) {}
    boolean supported(UUID player);
    default boolean controlSupported(UUID player){return false;}
    default boolean perspectiveSupported(UUID player){return false;}
    default boolean localLookSupported(UUID player){return false;}
    default boolean nameplateAlignmentSupported(UUID player){return false;}
    /** Starts/replaces one session in the given plugin namespace (owner). Returns its unpredictable token; unsupported peers reject the call. */
    UUID start(UUID player, ActionId owner, Pose pose, boolean capturePointer, int leaseMillis);
    boolean update(UUID player, UUID session, Pose pose, boolean capturePointer, int leaseMillis);
    void stop(UUID player, UUID session);
    /** Stop every active session owned by this identifier, e.g. on plugin disable. */
    void stopOwner(ActionId owner);
    Subscription onPointer(Consumer<Pointer> listener);
}

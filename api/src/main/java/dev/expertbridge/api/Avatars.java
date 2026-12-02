package dev.expertbridge.api;

import java.util.*;

/** Bridge-owned geometry profiles. All service operations run on the owning server thread.
 * Full replacement is an explicit capability; unsupported profiles fail rather than losing passes. */
public interface Avatars {
    int VERSION=7, MAX_PROFILE_BYTES=1_048_576, MAX_STATIC_VERTICES=16_384, MAX_PASSES=32;
    enum Capability { STATIC_QUADS, ACTOR_SKIN_CUTOUT, NATIVE_BONE_ANCHORS,
        CONTINUOUS_LIMBS, SHAPED_TORSO, SKIN_HAIR_PHYSICS, CONTACT_DEFORMATION,
        LOCAL_SURFACE_PICKING, EQUIPMENT_FIT, FIRST_PERSON, FULL_REPLACEMENT, ATTACHED_TEXT, NATIVE_APPEARANCE }
    enum Mode { ATTACHMENT, REPLACE, NATIVE_APPEARANCE }
    enum Anchor { ROOT, TORSO, HEAD, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }
    record Support(int version, Set<Capability> capabilities) {
        public Support { capabilities=Set.copyOf(capabilities);if(version<0||version>255)throw new IllegalArgumentException("Avatar version"); }
        /** Avatar capability admission only; does not negotiate free-touch activation policies. */
        public boolean accepts(Profile profile){return version==VERSION&&capabilities.containsAll(profile.required());}
        public static Support none(){return new Support(0,Set.of());}
    }
    /** Model-local block coordinates after the named bone's transform; normals are explicit. */
    record Vertex(float x,float y,float z,float u,float v,float nx,float ny,float nz,int argb) {
        public Vertex {
            for(float f:new float[]{x,y,z,u,v,nx,ny,nz})if(!Float.isFinite(f))throw new IllegalArgumentException("Nonfinite avatar vertex");
            if(Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))>4||u<0||u>1||v<0||v>1)throw new IllegalArgumentException("Avatar position/UV bounds");
            double n=(double)nx*nx+(double)ny*ny+(double)nz*nz;
            if(Math.abs(n-1)>0.002)throw new IllegalArgumentException("Avatar normal must be unit length");
        }
    }
    /** Four vertices per quad. Repeated final corner represents an original seam triangle. */
    record Pass(String id,Anchor anchor,List<Vertex> vertices) {
        public Pass { key(id);Objects.requireNonNull(anchor);vertices=List.copyOf(vertices);
            if(vertices.isEmpty()||vertices.size()%4!=0||vertices.size()>MAX_STATIC_VERTICES)throw new IllegalArgumentException("Avatar quad budget"); }
    }
    /** Bounded native recipe inputs. Units match the documented recipe; never executable code. */
    enum Parameter {
        TORSO_WIDTH("body.torso_width",4,12,8), WAIST_WIDTH("body.waist_width",3,10,8), HIP_WIDTH("body.hip_width",4,12,8),
        ARM_DEPTH("body.arm_depth",2,6,4), ARM_PIVOT_HEIGHT("body.arm_pivot_height",-4,4,0),
        HEAD_WIDTH("head.width",.5,1.75,1), HEAD_HEIGHT("head.height",.5,1.75,1), HEAD_DEPTH("head.depth",.5,1.75,1),
        SHAPE_OUTER("body.shape_outer",0,1,0), BREAST_ENABLED("breast.enabled",0,1,0), BREAST_SIZE("breast.size",0,1,.8),
        BREAST_SEPARATION("breast.separation",-4,4,0), BREAST_HEIGHT("breast.height",-8,8,-.5), BREAST_DEPTH("breast.depth",-8,8,-2.4),
        BREAST_ROTATION("breast.rotation",-180,180,25), BREAST_PHYSICS("breast.physics",0,1,1), BREAST_DUAL("breast.dual",0,1,0), BREAST_BOUNCE("breast.bounce",.05,3,1), BREAST_JACKET("breast.jacket",0,1,1), BREAST_PIXELS("breast.pixels",0,1,0),
        LEFT_PITCH("breast.left_pitch",-180,180,0), LEFT_YAW("breast.left_yaw",-180,180,0), LEFT_ROLL("breast.left_roll",-180,180,0),
        RIGHT_PITCH("breast.right_pitch",-180,180,0), RIGHT_YAW("breast.right_yaw",-180,180,0), RIGHT_ROLL("breast.right_roll",-180,180,0),
        HAIR_ENABLED("hair.enabled",0,1,0), HAIR_AXIS("hair.axis_y",0,8,2), HAIR_MOTION("hair.motion",0,25,8), HAIR_ANGLE("hair.angle",-35,35,0), HAIR_BONES("hair.bones",2,8,4), HAIR_DAMPING("hair.damping",.5,.95,.8),
        PIVOT_X("root.pivot_x",-32,32,0), PIVOT_Y("root.pivot_y",-32,32,0), PIVOT_Z("root.pivot_z",-32,32,0), MODEL_ROOT_COORDINATES("pose.model_root_coordinates",0,1,0), COMPOSE_CHEST_ROTATION("pose.compose_chest_rotation",0,1,0), NATIVE_FEATURES("passes.native_features",0,1,0), NAME_TAG("passes.name_tag",0,1,0), FIRST_PERSON_VIEW("passes.first_person",0,3,0), ARM_STYLE("body.arm_style",0,2,0),
        /** 0 immediate (omit for legacy bytes), 1 accepted free-touch-v2 target grant. */
        REPLACEMENT_ACTIVATION("render.activation",0,1,0),
        /** Omit for legacy/native bytes; even explicit0 requires the extension decoder. */
        EQUIPMENT_STORED_NORMAL_LIGHTING("equipment.stored_normal_lighting",0,1,0);
        public final String key;public final double min,max,defaultValue;
        Parameter(String key,double min,double max,double defaultValue){this.key=key;this.min=min;this.max=max;this.defaultValue=defaultValue;}
        public double validate(double value){if(!Double.isFinite(value)||value<min||value>max)throw new IllegalArgumentException("Avatar parameter "+key);if((this==ARM_STYLE||this==FIRST_PERSON_VIEW||this==HAIR_BONES||max==1&&min==0&&this!=BREAST_SIZE)&&value!=Math.rint(value))throw new IllegalArgumentException("Integral avatar parameter "+key);return value;}
        public static Parameter byKey(String key){for(var p:values())if(p.key.equals(key))return p;throw new IllegalArgumentException("Unregistered avatar parameter "+key);}
    }
    enum RootAnchor { CENTER, PELVIS, RIGHT_HAND, LEFT_HAND, RIGHT_SHOULDER, LEFT_SHOULDER, HEAD, FEET }
    record HumanoidRecipe(Map<Parameter,Double> parameters,RootAnchor rootAnchor,long volumeMask,String volumePixels,int volumeScale) {
        public HumanoidRecipe {parameters=Map.copyOf(parameters);Objects.requireNonNull(rootAnchor);Objects.requireNonNull(volumePixels);
            parameters.forEach((key,value)->key.validate(value));
            if((volumeMask&~((1L<<40)-1))!=0||volumeScale<1||volumeScale>8||!volumePixels.isEmpty()&&(volumePixels.length()!=40*volumeScale*volumeScale||!volumePixels.matches("[01]+")))throw new IllegalArgumentException("Avatar volume mask");}
        public double value(Parameter parameter){return parameters.getOrDefault(parameter,parameter.defaultValue);}
        public boolean enabled(Parameter parameter){return value(parameter)!=0;}
    }
    record Profile(String id,Mode mode,Set<Capability> required,List<Pass> passes,HumanoidRecipe humanoid,List<AttachedText.Glyph> glyphs) {
        public Profile(String id,Mode mode,Set<Capability> required,List<Pass> passes,HumanoidRecipe humanoid){this(id,mode,required,passes,humanoid,List.of());}
        public Profile(String id,Mode mode,Set<Capability> required,List<Pass> passes){this(id,mode,required,passes,null);}

        public Profile {
            key(id);Objects.requireNonNull(mode);passes=List.copyOf(passes);glyphs=AttachedText.validate(glyphs);
            if(humanoid!=null&&humanoid.enabled(Parameter.REPLACEMENT_ACTIVATION)&&mode!=Mode.REPLACE)throw new IllegalArgumentException("Free-touch activation requires humanoid replacement");
            var r=EnumSet.noneOf(Capability.class);r.addAll(required);
            r.addAll(Set.of(Capability.ACTOR_SKIN_CUTOUT,Capability.NATIVE_BONE_ANCHORS));
            if(!glyphs.isEmpty()){if(humanoid==null)throw new IllegalArgumentException("Attached text requires evaluated humanoid frame");r.add(Capability.ATTACHED_TEXT);}
            if(mode==Mode.NATIVE_APPEARANCE&&(humanoid==null||!passes.isEmpty()||!glyphs.isEmpty()))throw new IllegalArgumentException("Native appearance requires additive recipe only");
            if(humanoid==null)r.add(Capability.STATIC_QUADS);
            else {if(mode==Mode.ATTACHMENT)throw new IllegalArgumentException("Humanoid recipe requires explicit appearance ownership");
            if(mode==Mode.REPLACE)r.addAll(Set.of(Capability.CONTINUOUS_LIMBS,Capability.SHAPED_TORSO));else r.addAll(Set.of(Capability.NATIVE_APPEARANCE,Capability.EQUIPMENT_FIT));if(humanoid.enabled(Parameter.HAIR_ENABLED))r.add(Capability.SKIN_HAIR_PHYSICS);}
            if(mode==Mode.REPLACE)r.addAll(Set.of(Capability.FULL_REPLACEMENT,Capability.EQUIPMENT_FIT,Capability.FIRST_PERSON));
            required=Set.copyOf(r);
            if(humanoid==null&&passes.isEmpty()||passes.size()>MAX_PASSES)throw new IllegalArgumentException("Avatar pass budget");
            int total=0;var ids=new HashSet<String>();for(var p:passes){total+=p.vertices.size();if(!ids.add(p.id))throw new IllegalArgumentException("Duplicate avatar pass");}
            if(total>MAX_STATIC_VERTICES)throw new IllegalArgumentException("Avatar profile vertex budget");
        }
    }
    record Placement(String dimension,double x,double y,double z,float heading,float scale,boolean relativeToActor){
        public Placement(String dimension,double x,double y,double z,float heading,float scale){this(dimension,x,y,z,heading,scale,false);}
        public Placement{if(relativeToActor&&Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))>64)throw new IllegalArgumentException("Entity relative placement offset exceeds64blocks");Objects.requireNonNull(dimension);if(!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||dimension.length()>193||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))>30000000||!Float.isFinite(heading)||Math.abs(heading)>1000000||!Float.isFinite(scale)||scale<.05f||scale>16)throw new IllegalArgumentException("Avatar placement bounds");}
    }
    record Binding(UUID token,UUID actor,String profileHash,long revision,Placement placement) {
        public Binding(UUID token,UUID actor,String profileHash,long revision){this(token,actor,profileHash,revision,null);}
        public Binding {Objects.requireNonNull(token);Objects.requireNonNull(actor);hash(profileHash);if(revision<1)throw new IllegalArgumentException("Avatar revision");}
    }
    /** Local contact intent only. Servers still validate consent, reach, scene and target. */
    record Contact(UUID binding,long frame,long sequence,String surface,float x,float y,float z,float nx,float ny,float nz,float pressure) {
        public Contact {Objects.requireNonNull(binding);key(surface);if(frame<0||sequence<1)throw new IllegalArgumentException("Avatar contact sequence");
            new Vertex(x,y,z,0,0,nx,ny,nz,-1);if(!Float.isFinite(pressure)||pressure<0||pressure>1)throw new IllegalArgumentException("Avatar pressure");}
    }
    /** Current-epoch offered/acknowledged extension, not resource/frame readiness. */
    default boolean equipmentLightingSupported(UUID viewer){return false;}
    Support support(UUID viewer);
    String registerProfile(ActionId owner,Profile profile);
    /** Queue an owned detached profile without binding any world actor. Does not imply readiness. */
    default boolean prepare(UUID viewer,ActionId owner,String profileHash){return false;}
    /** True only after exact current-epoch profile validation acknowledgement. */
    default boolean profileReady(UUID viewer,ActionId owner,String profileHash){return false;}
    /** Policy1 profiles require per-viewer AvatarFreeTouches.releaseSupported before transfer/bind.
     * Support.accepts alone does not establish that prospective v2 contract. */
    Binding bind(UUID viewer,UUID actor,ActionId owner,String profileHash,int leaseMillis);
    /** True only after the current binding revision was installed and acknowledged by this viewer. */
    default boolean bindingReady(UUID viewer,UUID binding){return false;}
    default Binding bind(UUID viewer,UUID actor,ActionId owner,String profileHash,int leaseMillis,Placement placement){throw new UnsupportedOperationException("Avatar placement");}
    /** Opt-in AvatarRigSchema scalar/binary32 humanoid initial foreground barrier (not transform-only rigs). Raw binding remains installed for rig/resource admission.
     * Does not stage input, physics, cameras or continuous source ownership. */
    default boolean initialSourceSupported(UUID viewer){return false;}
    /** Separately negotiated initial-frame support for owned segmented-avatar scalar streams. */
    default boolean initialStreamSourceSupported(UUID viewer){return false;}
    /** Bind resource/rig state without enabling foreground until its exact authored initial sample is evaluated. */
    default Binding bindDormant(UUID viewer,UUID actor,ActionId owner,String profileHash,int leaseMillis,Placement placement){throw new UnsupportedOperationException("Initial avatar source gate unavailable");}
    /** Assign/refresh the provisional initial source after this owner has actually delivered it to this viewer.
     * A finite evaluated source sample opens the one-shot client barrier. Newer source revisions rescue not-yet-rendered viewers; an already opened client barrier stays open. Subsequent phase rendering retains legacy behavior. */
    default boolean revealInitialSource(UUID viewer,UUID binding,ActorControl.Reference source){return false;}
    /** Reveal only an owned, delivered scalar stream after separate stream-gate negotiation. */
    default boolean revealInitialStreamSource(UUID viewer,UUID binding,ActorControl.Reference source){return false;}
    boolean renew(UUID viewer,UUID binding,int leaseMillis);
    void unbind(UUID viewer,UUID binding);
    void stopOwner(ActionId owner);
    static void key(String value){if(value==null||!value.matches("[a-z0-9_./-]{1,96}"))throw new IllegalArgumentException("Avatar key");}
    static void hash(String value){if(value==null||!value.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Avatar hash");}
}

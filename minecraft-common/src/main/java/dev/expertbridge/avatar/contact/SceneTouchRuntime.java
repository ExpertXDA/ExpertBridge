package dev.expertbridge.avatar.contact;

import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import dev.expertbridge.avatar.physics.SurfaceDent;
import dev.expertbridge.avatar.model.BoneTransform;

public final class SceneTouchRuntime {
   public final SurfaceDent stroke = new SurfaceDent();
   public SceneTouchSurface surface;
   public final SceneStrokeResponse response = new SceneStrokeResponse();
   public final SceneContactReaction reaction = new SceneContactReaction();
   public String bone = "body";
   public String status = "touch.approach";
   public final Vector3f marker = new Vector3f();
   public final Vector3f markerNormal = new Vector3f(0.0F, 1.0F, 0.0F);
   private SceneTouchArm arm = new SceneTouchArm();
   private SceneSqueezeRuntime squeeze = new SceneSqueezeRuntime();
   private final SceneStrokePointer pointer = new SceneStrokePointer();
   private final Vector3f anchor = new Vector3f();
   private final Vector3f camera = new Vector3f();
   private final Vector3f aim = new Vector3f();
   private final Vector3f right = new Vector3f();
   private final Vector3f up = new Vector3f();
   private final Vector3f ray = new Vector3f();
   private final Vector3f target = new Vector3f();
   private final Vector3f normal = new Vector3f();
   private final Vector3f goal = new Vector3f();
   private final Vector3f lastPoint = new Vector3f();
   private final Vector3f lastNormal = new Vector3f();
   private final Vector3f filtered = new Vector3f();
   private double sampled = Double.NaN;
   private boolean validLast;
   private boolean hasPose;
   private float lastWeight;
   private BoneTransform lastArm = new BoneTransform();
   private BoneTransform lastFore = new BoneTransform();
   private Map<String, BoneTransform> pose = Map.of();
   public Vector3d origin = new Vector3d();

   public void guards(ContactGuards guards) { java.util.Objects.requireNonNull(guards).apply(stroke); }

   public void invalidate() {
      this.sampled = Double.NaN;
   }

   /** Reset on actor/world/session replacement, teleport or clock discontinuity. */
   public void reset() { sampled=Double.NaN;hasPose=validLast=false;lastWeight=0;pose=Map.of();stroke.depth=0;stroke.clearGuards();stroke.squeeze.active=false;stroke.squeeze.separateWeight=0;response.reset();reaction.clear();pointer.reset();arm=new SceneTouchArm();squeeze=new SceneSqueezeRuntime();surface=null;origin.zero(); }
   public synchronized Map<String,BoneTransform> update(ContactState state, double now, ContactActor actor, SceneTouchSurface frameSurface, org.joml.Vector3dc surfaceOrigin, float sceneScale, dev.expertbridge.avatar.model.BreastData data, boolean visible) {
      if(!Double.isFinite(now)||surfaceOrigin==null||!surfaceOrigin.isFinite())throw new IllegalArgumentException("Frame time/origin");
      ContactChecks.range(sceneScale,0.05f,16f);
      if(actor==null||frameSurface==null){reset();return Map.of();}
      if(!Double.isNaN(sampled)&&now<sampled)reset();
      if(now==sampled)return ContactActor.copy(pose);
      float dt=Double.isNaN(sampled)?0:(float)Math.min(2,now-sampled);sampled=now;
      this.surface=frameSurface.copy();this.origin.set(surfaceOrigin);
      Map<String,BoneTransform> authored=actor.pose();this.pose=authored;
      if(state.point.twoHanded())return ContactActor.copy(this.pose=this.squeeze.update(this,state,dt,actor,data,visible));
                     this.reaction.clear();
                     this.stroke.squeeze.separateWeight = 0.0F;
                     this.stroke.squeeze.active = false;
                     if (!this.hasPose) {
                        this.lastArm = authored.getOrDefault("right_arm", new BoneTransform()).copy();
                        this.lastFore = authored.getOrDefault("right_forearm", new BoneTransform()).copy();
                        this.hasPose = true;
                     }

                     Quaternionf view = SceneViewRotation.orientation(authored, actor.yaw());
                     view.transform(this.right.set(1.0F, 0.0F, 0.0F));
                     view.transform(this.up.set(0.0F, 1.0F, 0.0F));
                     this.response.follow(dt, this.right, this.up, state.x, state.y, state.weight * state.pressureFade);
                     this.bone = state.point.bone;

                     this.origin = new Vector3d(surfaceOrigin).add(this.response.shift.x, this.response.shift.y, this.response.shift.z);
                     this.surface.anchor(state.point, this.anchor);
                     this.surface.world.transformPosition(this.anchor);
                     Vector3d relative = actor.position().sub(this.origin);
                     SceneViewRotation.eye(authored, actor.yaw(), this.camera).add((float)relative.x, (float)relative.y, (float)relative.z);
                     float area = state.point.area / 32.0F * Math.max(0.05F, sceneScale);
                     this.aim.set(this.anchor).fma(state.x * area, this.right).fma(-state.y * area, this.up);
                     this.surface.inverse.transformPosition(this.camera);
                     this.surface.inverse.transformPosition(this.aim);
                     this.ray.set(this.aim).sub(this.camera);
                     boolean contact = this.pointer.pick(this.surface.mesh, this.camera, this.aim);
                     float requested = state.point.depth / 16.0F * (0.7F + 0.3F * state.pressureAmount) * state.weight * state.pressureFade;
                     boolean accepted = false;
                     this.arm.begin(authored, (float)relative.x, (float)relative.y, (float)relative.z, actor.yaw(), actor.slim(), state.weight, actor.shoulder(false));
                     if (contact) {
                        this.arm.begin(authored, (float)relative.x, (float)relative.y, (float)relative.z, actor.yaw(), actor.slim(), state.weight, actor.shoulder(false));
                        this.arm.seed(this.lastArm, this.lastFore);
                        this.stroke.center.set(this.pointer.point);
                        this.stroke.normal.set(this.pointer.normal);
                        this.stroke.radius = state.point.radius / 16.0F;
                        this.stroke.depth = this.response.depth;
                        this.surface.contactPatch(this.stroke);
                        this.stroke.displace(this.stroke.center.x, this.stroke.center.y, this.stroke.center.z, this.target);
                        this.surface.world.transformPosition(this.target);
                        this.surface.world.transformDirection(this.normal.set(this.stroke.normal)).normalize();
                        boolean clear = this.arm.fit(this.surface, this.target, this.normal, state.point.reachLimit, this.goal);
                        if (clear) {
                           this.arm.solve(this.goal, state.point.reachLimit, state.weight);
                           this.pose = this.arm.smooth(this.lastArm, this.lastFore, dt);
                           float gap = this.arm.palm.distance(this.goal);
                           this.stroke.depth = this.response.pressure(dt, requested, gap, this.arm.clear(this.surface));
                           this.status = gap < 0.025F
                              ? "touch.stroke"
                              : "touch.approach";
                           this.validLast = true;
                           this.lastPoint.set(this.stroke.center);
                           this.lastNormal.set(this.stroke.normal);
                           this.marker.set(this.target);
                           this.markerNormal.set(this.normal);
                           accepted = true;
                        }
                     }

                     if (!accepted) {
                        this.arm.begin(authored, (float)relative.x, (float)relative.y, (float)relative.z, actor.yaw(), actor.slim(), state.weight, actor.shoulder(false));
                        this.arm.seed(this.lastArm, this.lastFore);
                        if (!contact) {
                           this.surface.contactPatch(null);
                           this.surface.world.transformPosition(this.target.set(this.pointer.point));
                           this.surface.world.transformDirection(this.normal.set(this.pointer.normal)).normalize();
                           this.goal.set(this.target).fma(this.arm.clearance(this.normal), this.normal);
                        }

                        boolean moved = this.arm.followPointer(this.surface, this.goal, state.point.reachLimit, this.lastArm, this.lastFore);
                        this.pose = this.arm.smooth(this.lastArm, this.lastFore, dt);
                        this.stroke.depth = this.response.pressure(dt, 0.0F, 1.0F, false);
                        if (this.validLast) {
                           this.stroke.center.set(this.lastPoint);
                           this.stroke.normal.set(this.lastNormal);
                        }

                        this.status = moved
                           ? (contact ? "touch.reach" : "touch.aim")
                           : "touch.limit";
                        this.marker.set(this.target);
                        this.markerNormal.set(this.normal);
                     }

                     if (state.weight < this.lastWeight && this.lastWeight > 0.0F) {
                        this.pose = this.arm.release(this.lastArm, this.lastFore, 1.0F - state.weight / this.lastWeight);
                     }

                     if (state.weight <= 0.0F) {
                        this.stroke.depth = 0.0F;
                        this.response.depth = 0.0F;
                        this.pose = authored;
                     }

                     this.lastWeight = state.weight;
                     this.lastArm = this.pose.getOrDefault("right_arm", this.lastArm).copy();
                     this.lastFore = this.pose.getOrDefault("right_forearm", this.lastFore).copy();
                     return ContactActor.copy(this.pose);
   }
}

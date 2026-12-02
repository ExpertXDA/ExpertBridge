package dev.expertbridge.avatar.contact;

import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import dev.expertbridge.avatar.physics.SurfaceDent;
import dev.expertbridge.avatar.model.BreastData;

public final class SceneContactReaction {
   public final SoftContactPhysics[] halves = new SoftContactPhysics[]{new SoftContactPhysics(), new SoftContactPhysics()};
   private final Matrix4f inverse = new Matrix4f();
   private final Matrix4f partFrame = new Matrix4f();
   private final Vector3f point = new Vector3f();
   private final Vector3f normal = new Vector3f();
   private final Vector3f[] previous = new Vector3f[]{new Vector3f(), new Vector3f()};
   private final boolean[] touching = new boolean[2];
   private float contact;
   private float pressure;
   private float horizontal;
   private float vertical;
   private double age;
   public boolean separate;

   public void clear() {
      this.contact = this.pressure = this.horizontal = this.vertical = 0.0F;
      this.age = 0.0;
      this.separate = false;

      for (SoftContactPhysics half : this.halves) {
         half.clear();
      }

      Arrays.fill(this.touching, false);
   }

   public void update(SurfaceDent stroke, SceneTouchSurface surface, ContactState state, float dt, BreastData data, boolean visible) {
      finite(dt, state.weight, state.pressureAmount, state.x, state.y, state.point.depth, stroke.depth,
         stroke.squeeze.brushRadius, stroke.squeeze.separateWeight, data == null ? 1.0F : data.bounce);
      for (int i = 0; i < 2; i++) {
         if (!stroke.squeeze.contact[i].isFinite() || !stroke.squeeze.contactNormal[i].isFinite())
            throw new IllegalArgumentException("Non-finite contact sample");
      }
      float desired = state.weight > 0.0F ? Math.min(1.0F, stroke.depth / Math.max(1.0E-4F, state.point.depth / 16.0F)) * state.weight : 0.0F;
      this.expression(dt, desired, state.pressureAmount, state.x, state.y);
      this.separate = false;

      for (int i = 0; i < 2; i++) {
         boolean hit = false;
         float lateral = 0.0F;
         float frontal = 0.0F;
         float pitch = 0.0F;
         float roll = 0.0F;
         if (visible && desired > 0.001F) {
            surface.frame(i == 0 ? "right_breast" : "left_breast", this.partFrame);
            this.inverse.set(this.partFrame).invert();

            for (int j = 0; j < 2; j++) {
               this.inverse.transformPosition(this.point.set(stroke.squeeze.contact[j])).mul(16.0F);
               if (contains(i, this.point)) {
                  localNormal(this.partFrame, stroke.squeeze.contactNormal[j], this.normal);
                  float load = Math.min(0.14F, stroke.depth / Math.max(0.06F, stroke.squeeze.brushRadius) * (0.18F + 0.6F * this.pressure));
                  lateral = load * Math.abs(this.normal.x);
                  frontal = load * Math.abs(this.normal.z);
                  if (this.touching[i] && dt > 0.0F) {
                     pitch = Math.max(-4.0F, Math.min(4.0F, (this.point.y - this.previous[i].y) / dt * 4.0F)) * desired;
                     roll = Math.max(-4.0F, Math.min(4.0F, (this.point.x - this.previous[i].x) / dt * 4.0F)) * desired;
                  }

                  this.previous[i].set(this.point);
                  hit = true;
                  break;
               }
            }
         }

         this.touching[i] = hit;
         this.separate |= hit;
         this.halves[i].step(dt, lateral, frontal, pitch, roll, data != null && data.physics, data == null ? 1.0F : data.bounce);
      }

      stroke.squeeze.separateWeight = stroke.squeeze.separateWeight
         + ((this.separate ? 1 : 0) - stroke.squeeze.separateWeight) * (1.0F - (float)Math.exp(-Math.max(0.0F, dt) * 0.4F));
      if (state.weight <= 0.0F) {
         this.contact = 0.0F;
         stroke.squeeze.separateWeight = 0.0F;

         for (SoftContactPhysics half : this.halves) {
            half.clear();
         }

         Arrays.fill(this.touching, false);
      }
   }

   void expression(float dt, float amount, float held, float x, float y) {
      this.contact = this.contact + (amount - this.contact) * (1.0F - (float)Math.exp(-Math.max(0.0F, dt) * 0.25F));
      this.pressure = held;
      this.horizontal = x;
      this.vertical = y;
      this.age = this.age + Math.max(0.0F, dt);
   }

   static boolean contains(int half, Vector3fc p) {
      float lo = half == 0 ? -4.0F : 0.0F;
      float hi = half == 0 ? 0.0F : 4.0F;
      return p.x() >= lo - 0.45F && p.x() <= hi + 0.45F && p.y() >= -0.45F && p.y() <= 5.45F && p.z() >= -4.6F && p.z() <= 0.45F;
   }

   static Vector3f localNormal(Matrix4fc f, Vector3fc n, Vector3f out) {
      return out.set(
            (f.m00() * n.x() + f.m01() * n.y() + f.m02() * n.z()) / (float)Math.sqrt(f.m00() * f.m00() + f.m01() * f.m01() + f.m02() * f.m02()),
            (f.m10() * n.x() + f.m11() * n.y() + f.m12() * n.z()) / (float)Math.sqrt(f.m10() * f.m10() + f.m11() * f.m11() + f.m12() * f.m12()),
            (f.m20() * n.x() + f.m21() * n.y() + f.m22() * n.z()) / (float)Math.sqrt(f.m20() * f.m20() + f.m21() * f.m21() + f.m22() * f.m22())
         )
         .normalize();
   }

   /** Immutable deltas for the next render frame, never changes submitted geometry. */
   public record PartReaction(float scaleX, float scaleY, float scaleZ, float pitchRadians, float rollRadians) {}
   public record HeadReaction(float yawRadians, float pitchRadians, float rollRadians) {}

   public PartReaction part(int half) {
      if (half < 0 || half >= halves.length) throw new IllegalArgumentException("half");
      SoftContactPhysics motion = halves[half];
      return new PartReaction(motion.scaleX(), motion.scaleY(), motion.scaleZ(),
         (float)Math.toRadians(motion.pitch()), (float)Math.toRadians(motion.roll()));
   }

   public HeadReaction head(float strength,int seed){return head(strength,seed,dev.expertbridge.api.ContactHeadProgram.NONE);}
   public HeadReaction head(float strength,int seed,dev.expertbridge.api.ContactHeadProgram program){
    finite(strength);var inputs=java.util.List.of((double)contact,(double)pressure,(double)horizontal,(double)vertical,age,(double)Math.clamp(strength,0,1),Math.floorMod(seed,97)*.11);float[] result=new float[3];for(int i=0;i<3;i++){double value=dev.expertbridge.core.WorldMath.evaluate(program.axes().get(i),inputs,0,0,0);if(Math.abs(value)>180)throw new IllegalArgumentException("Contact head bound");result[i]=(float)Math.toRadians(value);}return new HeadReaction(result[0],result[1],result[2]);
   }

   private static void finite(float... values) {
      for (float value : values) if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite contact reaction input");
   }

}

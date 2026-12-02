package dev.expertbridge.client;
import java.util.Arrays;
import net.minecraft.client.model.geom.ModelPart;
import dev.expertbridge.avatar.physics.SoftContactPhysics;
/** Original contact response application; contact runtime supplies original per-half spring targets.
 * No independent scene clock. Call expression/step once, apply during canonical frame assembly. */
public final class AvatarContactReaction {
 public final SoftContactPhysics[] halves={new SoftContactPhysics(),new SoftContactPhysics()};
 private final boolean[] touching=new boolean[2];
 private float contact,pressure,horizontal,vertical;private double age;public boolean separate;
   public void clear() {
      this.contact = this.pressure = this.horizontal = this.vertical = 0.0F;
      this.age = 0.0;
      this.separate = false;

      for (SoftContactPhysics half : this.halves) {
         half.clear();
      }

      Arrays.fill(this.touching, false);
   }

   public void expression(float dt, float amount, float held, float x, float y) {
      this.contact = this.contact + (amount - this.contact) * (1.0F - (float)Math.exp(-Math.max(0.0F, dt) * 0.25F));
      this.pressure = held;
      this.horizontal = x;
      this.vertical = y;
      this.age = this.age + Math.max(0.0F, dt);
   }

   public void apply(ModelPart right, ModelPart left) {
      apply(right, this.halves[0]);
      apply(left, this.halves[1]);
   }

   private static void apply(ModelPart part, SoftContactPhysics motion) {
      part.xScale = part.xScale * motion.scaleX();
      part.yScale = part.yScale * motion.scaleY();
      part.zScale = part.zScale * motion.scaleZ();
      part.xRot = part.xRot + (float)Math.toRadians(motion.pitch());
      part.zRot = part.zRot + (float)Math.toRadians(motion.roll());
   }

   public void head(ModelPart head, float strength, int seed) {
      if (head != null && !(this.contact <= 0.0F)) {
         double phase = Math.floorMod(seed, 97) * 0.11;
         float w = this.contact * Math.max(0.0F, Math.min(1.0F, strength)) * (float) Math.PI / 180.0F;
         head.yRot = head.yRot + (this.horizontal * 3.0F + 4.0F * (float)Math.sin(this.age / 47.0 + phase)) * w;
         head.xRot = head.xRot + (1.5F + this.vertical * 2.0F + this.pressure * 1.5F + 1.8F * (float)Math.sin(this.age / 61.0 + phase)) * w;
         head.zRot = head.zRot + 2.5F * (float)Math.sin(this.age / 73.0 + phase + 0.7) * w;
      }
   }
}

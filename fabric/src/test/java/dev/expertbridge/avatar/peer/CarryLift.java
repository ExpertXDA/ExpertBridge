// Source-derived LovsPlayer 1.5.0, copyright 2026 webhm. See licenses.
package dev.expertbridge.avatar.peer;





public final class CarryLift {
   public static final int TICKS = 28;

   public static float pose(double age) {
      return TogetherMath.smooth(age / 18.0);
   }

   public static float lift(double age) {
      return TogetherMath.smooth((age - 8.0) / 20.0);
   }

   public static float heading(float from, float carrier, double age) {
      return TogetherMath.lerpAngleDegrees(pose(age), from, carrier + 90.0F);
   }

   public static Vec3d position(Vec3d from, float fromYaw, Vec3d carrier, float carrierYaw, double age) {
      float weight = pose(age);
      float facing = heading(fromYaw, carrierYaw, age);
      double scale = 0.9375;
      Vec3d start = from.add(0.0, 0.751 * scale, 0.0);
      double a = Math.toRadians(carrierYaw);
      Vec3d support = carrier.add(-Math.sin(a) * 0.42 - Math.cos(a) * 0.1, 1.05, Math.cos(a) * 0.42 - Math.sin(a) * 0.1);
      Vec3d pelvis = start.lerp(support, lift(age));
      double tilt = Math.toRadians(55.0F * weight);
      double yaw = Math.toRadians(facing);
      double side = 0.75 * scale * Math.sin(tilt);
      return pelvis.subtract(-Math.sin(yaw) * side, scale * (1.501 - 0.75 * Math.cos(tilt)), Math.cos(yaw) * side);
   }

   private CarryLift() {
   }
}

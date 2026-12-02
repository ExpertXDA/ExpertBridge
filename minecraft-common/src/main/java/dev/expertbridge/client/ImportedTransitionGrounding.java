// Adapted from LovsPlayer 1.5.0 AffectionRig floorBottom; copyright 2026 webhm. See licenses.
package dev.expertbridge.client;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.avatar.model.NpcBone;
/** Exact source transition contact floor, not the mesh's decorative geometry bounds. */
public final class ImportedTransitionGrounding {
 private ImportedTransitionGrounding(){}
 private static BoneTransform b(Map<String,BoneTransform> p,String id){return NpcBone.byId(id).clamped(p.getOrDefault(id,new BoneTransform()));}
 private static Matrix4f turn(Matrix4f m,BoneTransform b){return m.rotateZYX(b.rz*(float)(Math.PI/180),b.ry*(float)(Math.PI/180),b.rx*(float)(Math.PI/180));}
 public static float scaledFloor(Map<String,BoneTransform> pose,float scale){return floorBottom(pose)*scale/.9375f;}
   public static float floorBottom(Map<String, BoneTransform> p) {
      BoneTransform root = b(p, "root");
      Matrix4f frame = turn(
         new Matrix4f()
            .rotateY(180.0F * (float) (Math.PI / 180.0))
            .scale(-0.9375F, -0.9375F, 0.9375F)
            .translate(0.0F, -1.501F, 0.0F)
            .translate(root.shiftX / 16.0F, -root.height / 16.0F, root.shiftZ / 16.0F),
         root
      );
      float bottom = Float.POSITIVE_INFINITY;

      for (boolean right : new boolean[]{false, true}) {
         String side = right ? "right_" : "left_";
         Matrix4f leg = turn(new Matrix4f(frame).translate((right ? -1.9F : 1.9F) / 16.0F, 0.75F, 0.0F), b(p, side + "leg"));
         bottom = Math.min(bottom, boxBottom(leg, -2.3F, -0.3F, -2.3F, 2.3F, 6.3F, 2.3F));
         Matrix4f shin = turn(leg.translate(0.0F, 0.375F, 0.0F), b(p, side + "shin"));
         bottom = Math.min(bottom, boxBottom(shin, -2.3F, -1.3F, -2.3F, 2.3F, 6.3F, 2.3F));
      }

      return bottom;
   }

   static float boxBottom(Matrix4f frame, float x1, float y1, float z1, float x2, float y2, float z2) {
      float min = Float.POSITIVE_INFINITY;

      for (float x : new float[]{x1, x2}) {
         for (float y : new float[]{y1, y2}) {
            for (float z : new float[]{z1, z2}) {
               min = Math.min(min, frame.transformPosition(new Vector3f(x / 16.0F, y / 16.0F, z / 16.0F)).y);
            }
         }
      }

      return min;
   }

}

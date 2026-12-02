// Adapted from LovsPlayer 1.5.0 PlayerRigPose, copyright 2026 webhm. See native-body provenance/licenses.
package dev.expertbridge.client;

import java.util.HashMap;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.BoneTransform;

/** Post-sample authored coordinate conversion. Called once after authored/entry pose blending.
 * Ground offset is in pixels; joiningWeight is supplied by the scene runtime.
 * Returns deep defensive copies and never mutates a model or owns time. */
public final class AuthoredPoseCoordinates {
   public static Map<String, BoneTransform> resolve(Map<String, BoneTransform> sampled, float groundOffset,
             float joiningWeight, boolean modelRootCoordinates, boolean composeChestRotation) {
      if(!Float.isFinite(groundOffset)||!Float.isFinite(joiningWeight)||joiningWeight<0||joiningWeight>1)
         throw new IllegalArgumentException("Role pose input");
      Map<String,BoneTransform> pose=new HashMap<>();sampled.forEach((id,b)->pose.put(id,b.copy()));
      BoneTransform root=pose.computeIfAbsent("root",id->new BoneTransform());
      root.height-=Math.max(0,Math.min(20,groundOffset));
      if(modelRootCoordinates&&joiningWeight<1)pose.replaceAll((id,b)->BoneTransform.lerp(new BoneTransform(),b,joiningWeight));
      Map<String,BoneTransform> converted=modelRootCoordinates?(composeChestRotation?composeChest(pose):convert(pose)):pose;
      return java.util.Collections.unmodifiableMap(converted);
   }

   private static Map<String, BoneTransform> convert(Map<String, BoneTransform> pose) {
      HashMap<String, BoneTransform> result = new HashMap<>(pose);
      BoneTransform r = result.getOrDefault("root", new BoneTransform()).copy();
      float scale = 0.9375F;
      float pivot = (1.501F - 0.7F / scale) * 16.0F;
      float rad = (float) (Math.PI / 180.0);
      Vector3f shifted = new Quaternionf().rotationZYX(r.rz * rad, r.ry * rad, r.rx * rad).transform(new Vector3f(0.0F, pivot, 0.0F));
      r.shiftX = r.shiftX / scale - shifted.x;
      r.height = r.height / scale - pivot + shifted.y;
      r.shiftZ = r.shiftZ / scale - shifted.z;
      result.put("root", r);
      return result;
   }

   private static Map<String, BoneTransform> composeChest(Map<String, BoneTransform> pose) {
      Map<String, BoneTransform> result = convert(pose);
      BoneTransform body = pose.getOrDefault("body", new BoneTransform()).copy();
      BoneTransform chest = pose.getOrDefault("chest", new BoneTransform());
      body.ry = body.ry + chest.ry;
      body.height = body.shiftX = body.shiftZ = 0.0F;
      result.put("body", body);
      BoneTransform bend = new BoneTransform();
      float length = (float)Math.hypot(chest.rx, chest.rz);
      float rad = (float) (Math.PI / 180.0);
      if (length > 1.0E-4F) {
         Vector3f angles = new Quaternionf().rotationAxis(length * rad, chest.rx / length, 0.0F, -chest.rz / length).getEulerAnglesZYX(new Vector3f());
         bend.rx = angles.x / rad;
         bend.ry = angles.y / rad;
         bend.rz = angles.z / rad;
      }

      result.put("chest", bend);
      return result;
   }

   private AuthoredPoseCoordinates() {
   }
}

package dev.expertbridge.avatar.mesh;
// Extracted original methods; see extract_active_geometry.py and ACTIVE_PROVENANCE.json.
import org.joml.Quaternionf;
import org.joml.Vector3f;
public final class HairMesh {
   public static void renderHairRig(TransformStack stack, VertexSink out, int light, HairFrameInput entity, HairSettingsInput data, float partialTick) {
      float split = -8.5F + 9.0F * data.hairAxisY / 8.0F;
      float splitTextureV = 8.0F + data.hairAxisY;
      MeshFrame fixed = stack.peek();
      shellSides(out, fixed, light, -8.5F, split, 8.0F, splitTextureV);
      topFace(out, fixed, light);
      bottomFace(out, fixed, light);
      float phase = (entity.tickCount + partialTick + entity.id * 11.0F) * 0.11F;
      float speed = Math.min(1.0F, (float)entity.horizontalSpeed * 8.0F);
      int bones = data.hairBones;
      Quaternionf rotation = new Quaternionf();
      Quaternionf axisRotation = new Quaternionf();
      Vector3f corner = new Vector3f();

      for (int i = 0; i < bones; i++) {
         float t0 = (float)i / bones;
         float t1 = (i + 1.0F) / bones;
         float inertia = entity.hair;
         float a = strandAngle(data, phase, speed, i, 0.0F) + inertia;
         float x0 = mix(-4.5F, 4.5F, t0);
         float x1 = mix(-4.5F, 4.5F, t1);
         float u0 = mix(40.0F, 48.0F, t0);
         float u1 = mix(40.0F, 48.0F, t1);
         stack.push();
         safeStrand(stack, entity, (x0 + x1) * 0.5F, split, -4.5F, -a, true, x0, x1, rotation, axisRotation, corner);
         hairQuad(
            out, stack.peek(), light, x0, split, -4.5F, x1, split, -4.5F, x1, 0.5F, -4.5F, x0, 0.5F, -4.5F, u0, splitTextureV, u1, 16.0F, 0.0F, 0.0F, -1.0F
         );
         stack.pop();
         float backA = strandAngle(data, phase, speed, i, 1.9F) - inertia;
         stack.push();
         safeStrand(stack, entity, (x0 + x1) * 0.5F, split, 4.5F, backA, true, x0, x1, rotation, axisRotation, corner);
         hairQuad(
            out,
            stack.peek(),
            light,
            x1,
            split,
            4.5F,
            x0,
            split,
            4.5F,
            x0,
            0.5F,
            4.5F,
            x1,
            0.5F,
            4.5F,
            mix(56.0F, 64.0F, t0),
            splitTextureV,
            mix(56.0F, 64.0F, t1),
            16.0F,
            0.0F,
            0.0F,
            1.0F
         );
         stack.pop();
         float z0 = mix(-4.5F, 4.5F, t0);
         float z1 = mix(-4.5F, 4.5F, t1);
         float sideA = strandAngle(data, phase, speed, i, 3.6F) * 0.68F + inertia;
         stack.push();
         safeStrand(stack, entity, -4.5F, split, (z0 + z1) * 0.5F, sideA, false, z0, z1, rotation, axisRotation, corner);
         hairQuad(
            out,
            stack.peek(),
            light,
            -4.5F,
            split,
            z1,
            -4.5F,
            split,
            z0,
            -4.5F,
            0.5F,
            z0,
            -4.5F,
            0.5F,
            z1,
            mix(32.0F, 40.0F, t0),
            splitTextureV,
            mix(32.0F, 40.0F, t1),
            16.0F,
            -1.0F,
            0.0F,
            0.0F
         );
         stack.pop();
         float rightA = strandAngle(data, phase, speed, i, 5.2F) * 0.68F - inertia;
         stack.push();
         safeStrand(stack, entity, 4.5F, split, (z0 + z1) * 0.5F, -rightA, false, z0, z1, rotation, axisRotation, corner);
         hairQuad(
            out,
            stack.peek(),
            light,
            4.5F,
            split,
            z0,
            4.5F,
            split,
            z1,
            4.5F,
            0.5F,
            z1,
            4.5F,
            0.5F,
            z0,
            mix(48.0F, 56.0F, t0),
            splitTextureV,
            mix(48.0F, 56.0F, t1),
            16.0F,
            1.0F,
            0.0F,
            0.0F
         );
         stack.pop();
      }
   }

   private static void safeStrand(
      TransformStack stack,
      HairFrameInput frame,
      float x,
      float y,
      float z,
      float angle,
      boolean front,
      float lo,
      float hi,
      Quaternionf rotation,
      Quaternionf axisRotation,
      Vector3f corner
   ) {
      float gain = 1.0F;
      if (!strandClear(frame, x, y, z, angle, front, lo, hi, gain, rotation, axisRotation, corner)) {
         gain = directGain(frame, x, y, z, angle, front, lo, hi, rotation, axisRotation, corner);
         if (gain < 0.0F) {
            float low = 0.0F;
            float high = 1.0F;

            for (int i = 0; i < 14; i++) {
               float middle = (low + high) * 0.5F;
               if (strandClear(frame, x, y, z, angle, front, lo, hi, middle, rotation, axisRotation, corner)) {
                  low = middle;
               } else {
                  high = middle;
               }
            }

            gain = low;
         }
      }

      stack.translate(x / 16.0F, y / 16.0F, z / 16.0F);
      stack.multiply(strandRotation(frame, angle, front, gain, rotation, axisRotation));
      stack.translate(-x / 16.0F, -y / 16.0F, -z / 16.0F);
   }

   private static float directGain(
      HairFrameInput frame,
      float x,
      float y,
      float z,
      float angle,
      boolean front,
      float lo,
      float hi,
      Quaternionf rotation,
      Quaternionf axisRotation,
      Vector3f corner
   ) {
      if (front && frame.hairRoll != 0.0F) {
         return -1.0F;
      } else {
         float inward = front ? -Math.signum(z) * (frame.hairPitch + angle) : Math.signum(x) * (frame.hairRoll + angle);
         float height = 0.5F - y;
         if (!(inward <= 0.0F) && !(height <= 0.0F)) {
            double limit = Math.asin(Math.min(1.0F, 0.42000008F / height)) / Math.toRadians(inward);
            int step = ScalarMath.clamp((int)Math.floor(limit * 16384.0), 0, 16383);

            for (int correction = 0; correction < 4; correction++) {
               if (!strandClear(frame, x, y, z, angle, front, lo, hi, step / 16384.0F, rotation, axisRotation, corner)) {
                  if (step == 0) {
                     return -1.0F;
                  }

                  step--;
               } else {
                  if (step >= 16383 || !strandClear(frame, x, y, z, angle, front, lo, hi, (step + 1) / 16384.0F, rotation, axisRotation, corner)) {
                     return step / 16384.0F;
                  }

                  step++;
               }
            }

            return -1.0F;
         } else {
            return -1.0F;
         }
      }
   }

   private static Quaternionf strandRotation(HairFrameInput frame, float angle, boolean front, float gain, Quaternionf rotation, Quaternionf axisRotation) {
      return rotation.rotationXYZ((float)Math.toRadians(frame.hairPitch * gain), 0.0F, (float)Math.toRadians(frame.hairRoll * gain))
         .mul(axisRotation.rotationAxis((float)Math.toRadians(angle * gain), front ? 1.0F : 0.0F, 0.0F, front ? 0.0F : 1.0F));
   }

   private static boolean strandClear(
      HairFrameInput frame,
      float x,
      float y,
      float z,
      float angle,
      boolean front,
      float lo,
      float hi,
      float gain,
      Quaternionf rotation,
      Quaternionf axisRotation,
      Vector3f corner
   ) {
      Quaternionf q = strandRotation(frame, angle, front, gain, rotation, axisRotation);
      float sign = Math.signum(front ? z : x);

      for (int alongIndex = 0; alongIndex < 2; alongIndex++) {
         for (int heightIndex = 0; heightIndex < 2; heightIndex++) {
            float along = alongIndex == 0 ? lo : hi;
            float height = heightIndex == 0 ? y : 0.5F;
            Vector3f v = corner.set(front ? along : x, height, front ? z : along).sub(x, y, z).rotate(q).add(x, y, z);
            if (!Float.isFinite(v.x) || sign * (front ? v.z : v.x) < 4.08F) {
               return false;
            }
         }
      }

      return true;
   }

   private static float strandAngle(HairSettingsInput data, float phase, float speed, int index, float phaseOffset) {
      float strandPhase = phase + phaseOffset + index * 0.73F;
      float idle = (float)Math.sin(strandPhase) * data.hairMotion * 0.18F;
      float moving = (float)Math.sin(strandPhase * 1.73F) * speed * data.hairMotion * 0.45F;
      return data.hairAngle + idle + moving;
   }

   private static float mix(float a, float b, float t) {
      return a + (b - a) * t;
   }

   private static void shellSides(VertexSink b, MeshFrame p, int light, float y0, float y1, float v0, float v1) {
      if (!(y1 - y0 < 0.001F)) {
         hairQuad(b, p, light, -4.5F, y0, -4.5F, 4.5F, y0, -4.5F, 4.5F, y1, -4.5F, -4.5F, y1, -4.5F, 40.0F, v0, 48.0F, v1, 0.0F, 0.0F, -1.0F);
         hairQuad(b, p, light, 4.5F, y0, 4.5F, -4.5F, y0, 4.5F, -4.5F, y1, 4.5F, 4.5F, y1, 4.5F, 56.0F, v0, 64.0F, v1, 0.0F, 0.0F, 1.0F);
         hairQuad(b, p, light, -4.5F, y0, 4.5F, -4.5F, y0, -4.5F, -4.5F, y1, -4.5F, -4.5F, y1, 4.5F, 32.0F, v0, 40.0F, v1, -1.0F, 0.0F, 0.0F);
         hairQuad(b, p, light, 4.5F, y0, -4.5F, 4.5F, y0, 4.5F, 4.5F, y1, 4.5F, 4.5F, y1, -4.5F, 48.0F, v0, 56.0F, v1, 1.0F, 0.0F, 0.0F);
      }
   }

   private static void topFace(VertexSink b, MeshFrame p, int light) {
      hairQuad(b, p, light, -4.5F, -8.5F, 4.5F, 4.5F, -8.5F, 4.5F, 4.5F, -8.5F, -4.5F, -4.5F, -8.5F, -4.5F, 40.0F, 0.0F, 48.0F, 8.0F, 0.0F, -1.0F, 0.0F);
   }

   private static void bottomFace(VertexSink b, MeshFrame p, int light) {
      hairQuad(b, p, light, -4.5F, 0.5F, -4.5F, 4.5F, 0.5F, -4.5F, 4.5F, 0.5F, 4.5F, -4.5F, 0.5F, 4.5F, 48.0F, 0.0F, 56.0F, 8.0F, 0.0F, 1.0F, 0.0F);
   }

   private static void hairQuad(
      VertexSink b,
      MeshFrame p,
      int light,
      float ax,
      float ay,
      float az,
      float bx,
      float by,
      float bz,
      float cx,
      float cy,
      float cz,
      float dx,
      float dy,
      float dz,
      float u0,
      float v0,
      float u1,
      float v1,
      float nx,
      float ny,
      float nz
   ) {
      Vector3f n = RenderCompat.normal(p, nx, ny, nz, new Vector3f());
      hairVertex(b, p, light, ax, ay, az, u0, v0, n.x, n.y, n.z);
      hairVertex(b, p, light, dx, dy, dz, u0, v1, n.x, n.y, n.z);
      hairVertex(b, p, light, cx, cy, cz, u1, v1, n.x, n.y, n.z);
      hairVertex(b, p, light, bx, by, bz, u1, v0, n.x, n.y, n.z);
      hairVertex(b, p, light, ax, ay, az, u0, v0, -n.x, -n.y, -n.z);
      hairVertex(b, p, light, bx, by, bz, u1, v0, -n.x, -n.y, -n.z);
      hairVertex(b, p, light, cx, cy, cz, u1, v1, -n.x, -n.y, -n.z);
      hairVertex(b, p, light, dx, dy, dz, u0, v1, -n.x, -n.y, -n.z);
   }

   private static void hairVertex(VertexSink b, MeshFrame pose, int light, float x, float y, float z, float u, float v, float nx, float ny, float nz) {
      org.joml.Matrix4fc m = pose.getPositionMatrix();
      float sx = x / 16.0F;
      float sy = y / 16.0F;
      float sz = z / 16.0F;
      RenderCompat.vertex(
         b,
         m.m00() * sx + m.m10() * sy + m.m20() * sz + m.m30(),
         m.m01() * sx + m.m11() * sy + m.m21() * sz + m.m31(),
         m.m02() * sx + m.m12() * sy + m.m22() * sz + m.m32(),
         -1,
         u / 64.0F,
         v / 64.0F,
         655360,
         light,
         nx,
         ny,
         nz
      );
   }
}

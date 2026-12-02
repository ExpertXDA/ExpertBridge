package dev.expertbridge.avatar.mesh;
// Extracted original methods; see extract_active_geometry.py and ACTIVE_PROVENANCE.json.
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.BreastData;
public final class TorsoMesh {
   public static void renderTorsoFrustum(
      VertexSink out,
      MeshFrame pose,
      int light,
      int overlay,
      int color,
      float topHalf,
      float bottomHalf,
      float y0,
      float y1,
      float z0,
      float z1,
      float frontU0,
      float frontU1,
      float v0,
      float v1,
      float backU0,
      float backU1,
      float westU0,
      float westU1,
      float eastU0,
      float eastU1,
      boolean topCap,
      boolean skipFront
   ) {
      if (!skipFront) {
         torsoFront(
            out,
            pose,
            -topHalf,
            topHalf,
            -bottomHalf,
            bottomHalf,
            y0,
            y1,
            z0,
            frontU0,
            frontU1,
            v0,
            v1,
            Math.max(z0 < -2.1F ? 4.25F : 4.0F, Math.max(topHalf, bottomHalf)),
            color,
            overlay,
            light
         );
      }

      torsoBack(
         out,
         pose,
         -topHalf,
         topHalf,
         -bottomHalf,
         bottomHalf,
         y0,
         y1,
         z1,
         backU0,
         backU1,
         v0,
         v1,
         Math.max(z1 > 2.1F ? 4.25F : 4.0F, Math.max(topHalf, bottomHalf)),
         color,
         overlay,
         light
      );
      torsoWest(out, pose, -topHalf, -bottomHalf, y0, y1, z0, z1, westU0, westU1, v0, v1, color, overlay, light);
      torsoEast(out, pose, topHalf, bottomHalf, y0, y1, z0, z1, eastU0, eastU1, v0, v1, color, overlay, light);
      if (topCap) {
         breastTop(out, pose, -topHalf, topHalf, y0, z0, z1, frontU0, v0 - 4.0F, frontU1, v0, color, overlay, light);
      }
   }

   public static void torsoFront(
      VertexSink b,
      MeshFrame p,
      float xt0,
      float xt1,
      float xb0,
      float xb1,
      float y0,
      float y1,
      float z,
      float u0,
      float u1,
      float v0,
      float v1,
      float referenceHalf,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 0.0F, 0.0F, -1.0F, new Vector3f());
      float density = 4.0F / referenceHalf;
      breastEdgeVertex(b, p, xt1, y0, z, 24.0F + xt1 * density, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xt0, y0, z, 24.0F + xt0 * density, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xb0, y1, z, 24.0F + xb0 * density, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, xb1, y1, z, 24.0F + xb1 * density, v1, color, overlay, light, n);
   }

   public static void torsoBack(
      VertexSink b,
      MeshFrame p,
      float xt0,
      float xt1,
      float xb0,
      float xb1,
      float y0,
      float y1,
      float z,
      float u0,
      float u1,
      float v0,
      float v1,
      float referenceHalf,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 0.0F, 0.0F, 1.0F, new Vector3f());
      float density = 4.0F / referenceHalf;
      breastEdgeVertex(b, p, xt0, y0, z, 36.0F + xt0 * density, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xt1, y0, z, 36.0F + xt1 * density, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xb1, y1, z, 36.0F + xb1 * density, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, xb0, y1, z, 36.0F + xb0 * density, v1, color, overlay, light, n);
   }

   public static void torsoWest(
      VertexSink b,
      MeshFrame p,
      float xt,
      float xb,
      float y0,
      float y1,
      float z0,
      float z1,
      float u0,
      float u1,
      float v0,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f local = new Vector3f(-(y1 - y0), xb - xt, 0.0F).normalize();
      Vector3f n = RenderCompat.normal(p, local.x(), local.y(), 0.0F, new Vector3f());
      breastEdgeVertex(b, p, xt, y0, z0, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xt, y0, z1, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xb, y1, z1, u1, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, xb, y1, z0, u0, v1, color, overlay, light, n);
   }

   public static void torsoEast(
      VertexSink b,
      MeshFrame p,
      float xt,
      float xb,
      float y0,
      float y1,
      float z0,
      float z1,
      float u0,
      float u1,
      float v0,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f local = new Vector3f(y1 - y0, -(xb - xt), 0.0F).normalize();
      Vector3f n = RenderCompat.normal(p, local.x(), local.y(), 0.0F, new Vector3f());
      breastEdgeVertex(b, p, xt, y0, z1, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xt, y0, z0, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, xb, y1, z0, u0, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, xb, y1, z1, u1, v1, color, overlay, light, n);
   }

   public static void renderBreastPixelLayerFlat(
      VertexSink buffer,
      MeshFrame pose,
      int light,
      int overlay,
      int color,
      boolean right,
      BreastData settings,
      int textureScale
   ) {
      int scale = BreastData.safePixelScale(textureScale);
      int halfWidth = 4 * scale;
      int startX = right ? 0 : halfWidth;
      float step = 1.0F / scale;
      int height = 5 * scale;

      for (int y = 0; y < height; y++) {
         for (int localX = 0; localX < halfWidth; localX++) {
            int maskX = startX + localX;
            if (settings.volumePixelAt(maskX, y, scale)) {
               float x0 = right ? -4.0F + localX * step : localX * step;
               float y0 = y * step;
               float x1 = x0 + step;
               float y1 = y0 + step;
               float u0 = 20.0F + maskX * step;
               float v0 = 37.0F + y * step;
               float u1 = u0 + step;
               float v1 = v0 + step;
               float zFront = -4.12F;
               float zBack = -4.002F;
               breastFront(buffer, pose, x0, x1, y0, y1, zFront, u0, v0, u1, v1, color, overlay, light);
               if (y == 0 || !settings.volumePixelAt(maskX, y - 1, scale)) {
                  breastTop(buffer, pose, x0, x1, y0, zFront, zBack, u0, v0, u1, v1, color, overlay, light);
               }

               if (y + 1 == height || !settings.volumePixelAt(maskX, y + 1, scale)) {
                  breastBottom(buffer, pose, x0, x1, y1 + 0.01F, zFront, 0.0F, u0, v0, u1, v1, color, overlay, light);
               }

               if (maskX == 0 || !settings.volumePixelAt(maskX - 1, y, scale)) {
                  breastWest(buffer, pose, x0, y0, y1, zFront, zBack, u0, v0, u1, v1, color, overlay, light);
               }

               if (maskX + 1 == 8 * scale || !settings.volumePixelAt(maskX + 1, y, scale)) {
                  breastEast(buffer, pose, x1, y0, y1, zFront, zBack, u0, v0, u1, v1, color, overlay, light);
               }
            }
         }
      }
   }

   public static void renderBreastPixels(
      VertexSink buffer,
      MeshFrame pose,
      int light,
      int overlay,
      int color,
      boolean right,
      BreastData settings,
      float zFront,
      float zBack,
      float textureU,
      float textureV,
      int textureScale
   ) {
      int scale = BreastData.safePixelScale(textureScale);
      int halfWidth = 4 * scale;
      int startX = right ? 0 : halfWidth;
      float step = 1.0F / scale;

      for (int y = 0; y < 5 * scale; y++) {
         for (int localX = 0; localX < halfWidth; localX++) {
            int maskX = startX + localX;
            if (settings.volumePixelAt(maskX, y, scale)) {
               float x0 = right ? -4.0F + localX * step : localX * step;
               float x1 = x0 + step;
               renderBreastVoxel(
                  buffer, pose, light, overlay, color, x0, x1, y * step, (y + 1.0F) * step, zFront, zBack, textureU + maskX * step, textureV + y * step, step
               );
            }
         }
      }
   }

   public static void renderBreastVoxel(
      VertexSink buffer,
      MeshFrame pose,
      int light,
      int overlay,
      int color,
      float x0,
      float x1,
      float y0,
      float y1,
      float zFront,
      float zBack,
      float u,
      float v,
      float texel
   ) {
      breastFront(buffer, pose, x0, x1, y0, y1, zFront, u, v, u + texel, v + texel, color, overlay, light);
      breastTop(buffer, pose, x0, x1, y0, zFront, zBack, u, v, u + texel, v + texel, color, overlay, light);
      breastBottom(buffer, pose, x0, x1, y1, zFront, zBack, u, v, u + texel, v + texel, color, overlay, light);
      breastWest(buffer, pose, x0, y0, y1, zFront, zBack, u, v, u + texel, v + texel, color, overlay, light);
      breastEast(buffer, pose, x1, y0, y1, zFront, zBack, u, v, u + texel, v + texel, color, overlay, light);
   }

   public static void renderBreastBase(
      VertexSink buffer, MeshFrame pose, int light, int overlay, int color, float x0, float x1, int texU
   ) {
      float y0 = 0.0F;
      float y1 = 5.0F;
      float zFront = -4.0F;
      float zBack = 0.0F;
      breastFront(buffer, pose, x0, x1, y0, y1, zFront, texU + 4.0F, 21.0F, texU + 8.0F, 26.0F, color, overlay, light);
      breastBottom(buffer, pose, x0, x1, y1, zFront, zBack, texU + 4.0F, 25.0F, texU + 8.0F, 26.0F, color, overlay, light);
      breastTop(buffer, pose, x0, x1, y0, zFront, zBack, texU + 4.0F, 25.0F, texU + 8.0F, 27.0F, color, overlay, light);
      breastWest(buffer, pose, x0, y0, y1, zFront, zBack, texU, 21.0F, texU + 4.0F, 26.0F, color, overlay, light);
      breastEast(buffer, pose, x1, y0, y1, zFront, zBack, texU + 8.0F, 21.0F, texU + 12.0F, 26.0F, color, overlay, light);
   }

   public static void renderBreastJacketFlat(
      VertexSink buffer, MeshFrame pose, int light, int overlay, int color, boolean right
   ) {
      float x0 = right ? -4.0F : 0.0F;
      float x1 = right ? 0.0F : 4.0F;
      float u0 = right ? 20.0F : 24.0F;
      float zFront = -4.12F;
      float zBack = -4.002F;
      breastFront(buffer, pose, x0, x1, 0.0F, 5.0F, zFront, u0, 37.0F, u0 + 4.0F, 42.0F, color, overlay, light);
      breastTop(buffer, pose, x0, x1, 0.0F, zFront, zBack, u0, 37.0F, u0 + 4.0F, 38.0F, color, overlay, light);
      breastBottom(buffer, pose, x0, x1, 5.01F, zFront, 0.0F, u0, 41.0F, u0 + 4.0F, 42.0F, color, overlay, light);
      if (right) {
         breastWest(buffer, pose, x0, 0.0F, 5.0F, zFront, zBack, u0, 37.0F, u0 + 1.0F, 42.0F, color, overlay, light);
      } else {
         breastEast(buffer, pose, x1, 0.0F, 5.0F, zFront, zBack, u0 + 3.0F, 37.0F, u0 + 4.0F, 42.0F, color, overlay, light);
      }
   }

   public static void breastFront(
      VertexSink b,
      MeshFrame p,
      float x0,
      float x1,
      float y0,
      float y1,
      float z,
      float u0,
      float v0,
      float u1,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 0.0F, 0.0F, -1.0F, new Vector3f());
      breastEdgeVertex(b, p, x1, y0, z, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x0, y0, z, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x0, y1, z, u0, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y1, z, u1, v1, color, overlay, light, n);
   }

   public static void breastBack(
      VertexSink b,
      MeshFrame p,
      float x0,
      float x1,
      float y0,
      float y1,
      float z,
      float u0,
      float v0,
      float u1,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 0.0F, 0.0F, 1.0F, new Vector3f());
      breastEdgeVertex(b, p, x0, y0, z, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y0, z, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y1, z, u1, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x0, y1, z, u0, v1, color, overlay, light, n);
   }

   public static void breastBottom(
      VertexSink b,
      MeshFrame p,
      float x0,
      float x1,
      float y,
      float z0,
      float z1,
      float u0,
      float v0,
      float u1,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 0.0F, 1.0F, 0.0F, new Vector3f());
      breastEdgeVertex(b, p, x0, y, z0, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y, z0, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y, z1, u1, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x0, y, z1, u0, v1, color, overlay, light, n);
   }

   public static void breastTop(
      VertexSink b,
      MeshFrame p,
      float x0,
      float x1,
      float y,
      float z0,
      float z1,
      float u0,
      float v0,
      float u1,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 0.0F, -1.0F, 0.0F, new Vector3f());
      breastEdgeVertex(b, p, x0, y, z1, u0, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y, z1, u1, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x1, y, z0, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x0, y, z0, u0, v0, color, overlay, light, n);
   }

   public static void breastWest(
      VertexSink b,
      MeshFrame p,
      float x,
      float y0,
      float y1,
      float z0,
      float z1,
      float u0,
      float v0,
      float u1,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, -1.0F, 0.0F, 0.0F, new Vector3f());
      breastEdgeVertex(b, p, x, y0, z0, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x, y0, z1, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x, y1, z1, u1, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x, y1, z0, u0, v1, color, overlay, light, n);
   }

   public static void breastEast(
      VertexSink b,
      MeshFrame p,
      float x,
      float y0,
      float y1,
      float z0,
      float z1,
      float u0,
      float v0,
      float u1,
      float v1,
      int color,
      int overlay,
      int light
   ) {
      Vector3f n = RenderCompat.normal(p, 1.0F, 0.0F, 0.0F, new Vector3f());
      breastEdgeVertex(b, p, x, y0, z1, u1, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x, y0, z0, u0, v0, color, overlay, light, n);
      breastEdgeVertex(b, p, x, y1, z0, u0, v1, color, overlay, light, n);
      breastEdgeVertex(b, p, x, y1, z1, u1, v1, color, overlay, light, n);
   }

   public static void breastEdgeVertex(
      VertexSink buffer, MeshFrame frame, float x, float y, float z, float u, float v, int color, int overlay, int light, Vector3f normal
   ) {
      Vector3f point = frame.transformPosition(x / 16.0F, y / 16.0F, z / 16.0F, new Vector3f());
      RenderCompat.vertex(buffer, point.x(), point.y(), point.z(), color, u / 64.0F, v / 64.0F, overlay, light, normal.x(), normal.y(), normal.z());
   }

   public static void breastEdgeVertex(
      VertexSink buffer, org.joml.Matrix4fc matrix, float x, float y, float z, float u, float v, int color, int overlay, int light, Vector3f normal
   ) {
      Vector3f point = matrix.transformPosition(x / 16.0F, y / 16.0F, z / 16.0F, new Vector3f());
      RenderCompat.vertex(buffer, point.x(), point.y(), point.z(), color, u / 64.0F, v / 64.0F, overlay, light, normal.x(), normal.y(), normal.z());
   }

   public static void renderShapedChestOuterFront(
      VertexSink out, MeshFrame pose, int light, int overlay, int color, float topHalf, float bottomHalf, int skinScale, boolean adaptiveChestOuter, BreastData breastData
   ) {
      int scale = BreastData.safePixelScale(skinScale);
      int width = 8 * scale;
      int rows = 6 * scale;
      float step = 1.0F / scale;

      for (int row = 0; row < rows; row++) {
         float rowT0 = (float)row / rows;
         float rowT1 = (row + 1.0F) / rows;
         float h0 = ScalarMath.lerp(rowT0, topHalf, bottomHalf);
         float h1 = ScalarMath.lerp(rowT1, topHalf, bottomHalf);
         float y0 = -6.0F + row * step;
         float y1 = y0 + step;

         for (int px = 0; px < width; px++) {
            boolean followsBreast = adaptiveChestOuter
               && breastData != null
               && row >= scale
               && (!breastData.pixelVolume || breastData.volumePixelAt(px, row - scale, scale));
            if (!followsBreast) {
               float f0 = (float)px / width;
               float f1 = (px + 1.0F) / width;
               float reference = Math.max(4.25F, Math.max(topHalf, bottomHalf));
               float xt0 = ScalarMath.clamp(ScalarMath.lerp(f0, -reference, reference), -h0, h0);
               float xt1 = ScalarMath.clamp(ScalarMath.lerp(f1, -reference, reference), -h0, h0);
               float xb0 = ScalarMath.clamp(ScalarMath.lerp(f0, -reference, reference), -h1, h1);
               float xb1 = ScalarMath.clamp(ScalarMath.lerp(f1, -reference, reference), -h1, h1);
               if (xt0 != xt1 || xb0 != xb1) {
                  torsoFront(
                     out,
                     pose,
                     xt0,
                     xt1,
                     xb0,
                     xb1,
                     y0,
                     y1,
                     -2.25F,
                     20.0F + px * step,
                     20.0F + (px + 1.0F) * step,
                     36.0F + row * step,
                     36.0F + (row + 1.0F) * step,
                     reference,
                     color,
                     overlay,
                     light
                  );
               }
            }
         }
      }
   }
}

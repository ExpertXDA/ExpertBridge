// Source LovsPlayer 1.5.0, copyright 2026 webhm. See free-touch provenance.
package dev.expertbridge.avatar.freetouch;

import dev.expertbridge.avatar.mesh.VertexSink;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;


public final class TorsoTouchMesh implements VertexSink {
   private final float[][] data = new float[4][16];
   private final Vector3f[] local = new Vector3f[]{new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
   private final Matrix4f matrix = new Matrix4f();
   private final Matrix4f inverse = new Matrix4f();
   private final Matrix3f normals = new Matrix3f();
   private final Vector3f at = new Vector3f();
   private final Vector3f normal = new Vector3f();
   private final Vector3f faceNormal = new Vector3f();
   private VertexSink out;
   private TorsoContact dent;
   private int count;

   public TorsoTouchMesh begin(VertexSink out, Matrix4fc posedBone, TorsoContact dent) {
      if (this.count != 0) {
         throw new IllegalStateException("Incomplete torso quad");
      } else {
         this.out = out;
         this.dent = dent;
         this.matrix.set(posedBone).scale(0.0625F);
         this.inverse.set(this.matrix).invert();
         this.normals.set(this.matrix).invert().transpose();
         dent.normal(this.faceNormal);
         this.normals.transform(this.faceNormal).normalize();
         return this;
      }
   }

   public VertexSink vertex(double x, double y, double z) {
      float[] d = this.data[this.count];
      d[0] = (float)x;
      d[1] = (float)y;
      d[2] = (float)z;
      return this;
   }

   public VertexSink color(int red, int green, int blue, int alpha) {
      float[] d = this.data[this.count];
      d[3] = red;
      d[4] = green;
      d[5] = blue;
      d[6] = alpha;
      return this;
   }

   public VertexSink texture(float u, float v) {
      this.data[this.count][7] = u;
      this.data[this.count][8] = v;
      return this;
   }

   public VertexSink overlay(int u, int v) {
      this.data[this.count][9] = u;
      this.data[this.count][10] = v;
      return this;
   }

   public VertexSink light(int u, int v) {
      this.data[this.count][11] = u;
      this.data[this.count][12] = v;
      return this;
   }

   public VertexSink normal(float x, float y, float z) {
      float[] d = this.data[this.count];
      d[13] = x;
      d[14] = y;
      d[15] = z;
      return this;
   }

   @Override
   public void next() {
      if (++this.count == 4) {
         this.quad();
         this.count = 0;
      }
   }

   private void raw(float[] d) {
      this.out
         .vertex(d[0], d[1], d[2])
         .color((int)d[3], (int)d[4], (int)d[5], (int)d[6])
         .texture(d[7], d[8])
         .overlay((int)d[9], (int)d[10])
         .light((int)d[11], (int)d[12])
         .normal(d[13], d[14], d[15])
         .next();
   }

   private void quad() {
      if (!(this.dent.depth <= 1.0E-5F) && !(this.faceNormal.dot(this.data[0][13], this.data[0][14], this.data[0][15]) < 0.98F)) {
         for (int i = 0; i < 4; i++) {
            this.inverse.transformPosition(this.local[i].set(this.data[i][0], this.data[i][1], this.data[i][2]));
         }

         int nx = Math.min(32, Math.max(1, (int)Math.ceil(this.local[0].distance(this.local[1]) * 2.0F - 1.0E-4F)));
         int ny = Math.min(24, Math.max(1, (int)Math.ceil(this.local[0].distance(this.local[3]) * 2.0F - 1.0E-4F)));

         for (int y = 0; y < ny; y++) {
            for (int x = 0; x < nx; x++) {
               this.emit((float)x / nx, (float)y / ny);
               this.emit((x + 1.0F) / nx, (float)y / ny);
               this.emit((x + 1.0F) / nx, (y + 1.0F) / ny);
               this.emit((float)x / nx, (y + 1.0F) / ny);
            }
         }
      } else {
         for (float[] d : this.data) {
            this.raw(d);
         }
      }
   }

   private float blend(int i, float u, float v) {
      return (this.data[0][i] * (1.0F - u) + this.data[1][i] * u) * (1.0F - v) + (this.data[3][i] * (1.0F - u) + this.data[2][i] * u) * v;
   }

   private void emit(float u, float v) {
      this.at.set(this.local[0]).mul((1.0F - u) * (1.0F - v)).fma(u * (1.0F - v), this.local[1]).fma(u * v, this.local[2]).fma((1.0F - u) * v, this.local[3]);
      this.dent.deformedNormal(this.at.x, this.at.y, this.at.z, this.normal);
      this.normals.transform(this.normal).normalize();
      this.dent.displaced(this.at.x, this.at.y, this.at.z, this.at);
      this.matrix.transformPosition(this.at);
      this.out
         .vertex(this.at.x, this.at.y, this.at.z)
         .color(Math.round(this.blend(3, u, v)), Math.round(this.blend(4, u, v)), Math.round(this.blend(5, u, v)), Math.round(this.blend(6, u, v)))
         .texture(this.blend(7, u, v), this.blend(8, u, v))
         .overlay(Math.round(this.blend(9, u, v)), Math.round(this.blend(10, u, v)))
         .light(Math.round(this.blend(11, u, v)), Math.round(this.blend(12, u, v)))
         .normal(this.normal.x, this.normal.y, this.normal.z)
         .next();
   }
}

package dev.expertbridge.avatar.contact;
import java.util.*;
import org.joml.*;
import dev.expertbridge.avatar.physics.SurfaceDent;
/** Solver-owned query scratch over copied, sealed frame geometry. No model reevaluation. */
public final class SceneTouchSurface {
 public final SurfaceSnapshot mesh; final SurfaceSnapshot[] volumes; final Matrix4f[] volumeFrames;
 final boolean hasVolumes; public final Matrix4f world,inverse; private final Map<String,Matrix4f> bones;
 private final Vector3f a=new Vector3f(),b=new Vector3f(),collisionEnd=new Vector3f();
 private final SurfaceSnapshot.Hit seed=new SurfaceSnapshot.Hit(); private SurfaceDent contact,otherContact;
 private final SurfaceSnapshot.HitFilter collisionFilter=this::blocksArm;
 public SceneTouchSurface(SurfaceSnapshot mesh,Matrix4fc world,Map<String,? extends Matrix4fc> bones,SurfaceSnapshot[] volumes,Matrix4fc[] volumeFrames){
  ContactChecks.matrix(world);this.mesh=Objects.requireNonNull(mesh).freeze();this.world=new Matrix4f(world);inverse=new Matrix4f(world).invert();this.bones=new LinkedHashMap<>();
  bones.forEach((k,v)->{ContactChecks.matrix(v);this.bones.put(k,new Matrix4f(v));});
  hasVolumes=volumes!=null; if(hasVolumes&&(volumes.length!=2||volumeFrames==null||volumeFrames.length!=2))throw new IllegalArgumentException("Two volumes required");
  this.volumes=new SurfaceSnapshot[2];this.volumeFrames=new Matrix4f[2];if(hasVolumes)for(int i=0;i<2;i++){ContactChecks.matrix(volumeFrames[i]);this.volumes[i]=volumes[i].freeze();this.volumeFrames[i]=new Matrix4f(volumeFrames[i]);}
 }
 public SceneTouchSurface(SurfaceSnapshot mesh,Matrix4fc world,Map<String,? extends Matrix4fc> bones){this(mesh,world,bones,null,null);}
 public SceneTouchSurface copy(){return new SceneTouchSurface(mesh,world,bones,hasVolumes?volumes:null,hasVolumes?volumeFrames:null);}
 public Matrix4f frame(String id,Matrix4f out){Matrix4f m=bones.get(id);if(m==null)throw new IllegalArgumentException("Missing frame bone: "+id);return out.set(m);}
   void contactPatch(SurfaceDent dent) {
      this.contact = dent;
      this.otherContact = null;
   }

   void contactPatches(SurfaceDent first, SurfaceDent second) {
      this.contact = first;
      this.otherContact = second;
   }

   private boolean blocksArm(float x, float y, float z, float nx, float ny, float nz) {
      return this.blocksPatch(this.contact, x, y, z, nx, ny, nz) && this.blocksPatch(this.otherContact, x, y, z, nx, ny, nz);
   }

   private boolean blocksPatch(SurfaceDent contact, float x, float y, float z, float nx, float ny, float nz) {
      if (contact != null && !(this.collisionEnd.distanceSquared(x, y, z) > 0.0576F)) {
         float dx = x - contact.center.x;
         float dy = y - contact.center.y;
         float dz = z - contact.center.z;
         float h = dx * contact.normal.x + dy * contact.normal.y + dz * contact.normal.z;
         float radius = contact.radius + 0.025F;
         return java.lang.Math.abs(h) > contact.depth + 0.025F
            || dx * dx + dy * dy + dz * dz - h * h > radius * radius
            || nx * contact.normal.x + ny * contact.normal.y + nz * contact.normal.z < (this.otherContact != null ? -0.05F : 0.5F);
      } else {
         return true;
      }
   }

   public Vector3f anchor(ContactState.Point point, Vector3f out) {
      Matrix4f matrix = this.frame(point.bone,new Matrix4f());
      if (point.anchored) {
         out.set(point.anchorX, point.anchorY, point.anchorZ).div(16.0F);
      } else {
         float y = -6.0F + point.v * 6.0F;
         out.set((point.u - 0.5F) * 8.0F, y, -2.25F);
         if (point.face == 1) {
            out.z = 2.25F;
         } else if (point.face > 1) {
            out.set(point.face == 2 ? -4.25F : 4.25F, y, (point.u - 0.5F) * 4.0F);
         }

         out.div(16.0F);
      }

      matrix.transformPosition(out);
      return out;
   }

 public ContactState.Point bind(Vector3fc position,ContactState.Point prior){
 String nearest="body";float best=Float.POSITIVE_INFINITY;Vector3f p=new Vector3f();
 for(String id:new String[]{"head","chest","body","right_arm","right_forearm","left_arm","left_forearm","right_leg","right_shin","left_leg","left_shin","right_breast","left_breast"}){if(!bones.containsKey(id))continue;new Matrix4f(bones.get(id)).invert().transformPosition(p.set(position)).mul(16);float y=id.equals("head")?-4:(!id.equals("body")&&!id.equals("chest")?(id.endsWith("breast")?0:3):-3);float score=p.distanceSquared(0,y,0);if(score<best){best=score;nearest=id;}}
 frame(nearest,new Matrix4f()).invert().transformPosition(p.set(position)).mul(16);
 return new ContactState.Point(nearest,prior.mode,prior.face,true,p.x,p.y,p.z,prior.u,prior.v,prior.area,prior.radius,prior.depth,prior.reachLimit);
 }
   public boolean clear(Vector3fc from, Vector3fc to, float inset) {
      this.inverse.transformPosition(this.a.set(from));
      this.inverse.transformPosition(this.b.set(to));
      this.collisionEnd.set(this.b);
      this.b.sub(this.a);
      float length = this.b.length();
      return length < inset || !this.mesh.ray(this.a, this.b, length - inset, this.seed, false, this.collisionFilter);
   }
}

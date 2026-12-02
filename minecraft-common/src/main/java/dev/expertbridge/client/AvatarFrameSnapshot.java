package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import net.minecraft.resources.Identifier;
import java.util.List;
/** All geometry is copied after native final pose evaluation, before collector-delayed execution. */
public record AvatarFrameSnapshot(Identifier skin,List<Pass> passes,int light,int overlay) {
 public AvatarFrameSnapshot{passes=List.copyOf(passes);}
 public record Vertex(float x,float y,float z,float u,float v,float nx,float ny,float nz,int argb) {
  public Vertex{for(float f:new float[]{x,y,z,u,v,nx,ny,nz})if(!Float.isFinite(f))throw new IllegalArgumentException("Nonfinite posed avatar vertex");}
 }
 public enum Material { SKIN_TRANSLUCENT, SKIN_CUTOUT, SKIN_CUTOUT_CULLED, SKIN_SOLID }
 public record Pass(List<Vertex> vertices,Material material){public Pass{vertices=List.copyOf(vertices);java.util.Objects.requireNonNull(material);}public Pass(List<Vertex> vertices){this(vertices,Material.SKIN_CUTOUT);}}
}

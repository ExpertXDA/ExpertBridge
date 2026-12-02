package dev.expertbridge.avatar.mesh;
import java.util.ArrayList;
import java.util.List;
/** Immutable completed geometry, suitable for delayed render submission without mutable physics. */
public record MeshBuffer(List<Vertex> vertices) {
 public MeshBuffer { vertices=List.copyOf(vertices);if(vertices.size()%4!=0)throw new IllegalArgumentException("Incomplete quad"); }
 public record Vertex(float x,float y,float z,int red,int green,int blue,int alpha,float u,float v,int overlayU,int overlayV,int lightU,int lightV,float nx,float ny,float nz) {
  public int argb(){return alpha<<24|red<<16|green<<8|blue;}
  public int packedOverlay(){return overlayU|overlayV<<16;}
  public int packedLight(){return lightU|lightV<<16;}
 }
 public static final class Builder implements VertexSink {
  private final List<Vertex> vertices=new ArrayList<>();
  private float x,y,z,u,v,nx,ny,nz;private int red,green,blue,alpha,overlayU,overlayV,lightU,lightV;
  public VertexSink vertex(double x,double y,double z){this.x=(float)x;this.y=(float)y;this.z=(float)z;return this;}
  public VertexSink color(int r,int g,int b,int a){red=r;green=g;blue=b;alpha=a;return this;}
  public VertexSink texture(float u,float v){this.u=u;this.v=v;return this;}
  public VertexSink overlay(int u,int v){overlayU=u;overlayV=v;return this;}
  public VertexSink light(int u,int v){lightU=u;lightV=v;return this;}
  public VertexSink normal(float x,float y,float z){nx=x;ny=y;nz=z;return this;}
  public void next(){vertices.add(new Vertex(x,y,z,red,green,blue,alpha,u,v,overlayU,overlayV,lightU,lightV,nx,ny,nz));}
  public MeshBuffer snapshot(){return new MeshBuffer(vertices);}
 }
}

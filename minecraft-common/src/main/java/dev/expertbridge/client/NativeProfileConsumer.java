package dev.expertbridge.client;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.geom.ModelPart;
import dev.expertbridge.avatar.mesh.VertexSink;
/** Exact attribute bridge for ModelPart's complete addVertex method, not a draw call. */
final class NativeProfileConsumer implements VertexConsumer {
 private final VertexSink out;
 private NativeProfileConsumer(VertexSink out){this.out=out;}
 static void part(ModelPart part,PoseStack stack,VertexSink sink,int light,int overlay,int color){part.render(stack,new NativeProfileConsumer(sink),light,overlay,color);}
 public VertexConsumer addVertex(float x,float y,float z){out.vertex(x,y,z);return this;}
 public VertexConsumer setColor(int r,int g,int b,int a){out.color(r,g,b,a);return this;}
 public VertexConsumer setColor(int argb){return setColor(argb>>16&255,argb>>8&255,argb&255,argb>>>24);}
 public VertexConsumer setUv(float u,float v){out.texture(u,v);return this;}
 public VertexConsumer setUv1(int u,int v){out.overlay(u,v);return this;}
 public VertexConsumer setUv2(int u,int v){out.light(u,v);return this;}
 public VertexConsumer setNormal(float x,float y,float z){out.normal(x,y,z);out.next();return this;}
 public VertexConsumer setLineWidth(float width){return this;}
}

package dev.expertbridge.avatar.mesh;
import org.joml.Vector3f;
final class RenderCompat {
    static Vector3f normal(MeshFrame pose,float x,float y,float z,Vector3f out) {
        pose.transformNormal(x,y,z,out);
        if (Math.abs(out.lengthSquared()-1.0F)>1.0E-5F) out.normalize();
        return out;
    }
    static void vertex(VertexSink out,float x,float y,float z,int color,float u,float v,int overlay,int light,float nx,float ny,float nz) {
        out.vertex(x,y,z).color(color>>16&255,color>>8&255,color&255,color>>>24)
           .texture(u,v).overlay(overlay&65535,overlay>>>16&65535).light(light&65535,light>>>16&65535).normal(nx,ny,nz).next();
    }
}

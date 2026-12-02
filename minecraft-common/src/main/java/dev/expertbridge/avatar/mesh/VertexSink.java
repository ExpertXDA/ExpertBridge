package dev.expertbridge.avatar.mesh;
/** Quad stream; seam triangles retain the original duplicated fourth corner. */
public interface VertexSink {
    VertexSink vertex(double x,double y,double z);
    VertexSink color(int red,int green,int blue,int alpha);
    VertexSink texture(float u,float v);
    VertexSink overlay(int u,int v);
    VertexSink light(int u,int v);
    VertexSink normal(float x,float y,float z);
    void next();
}

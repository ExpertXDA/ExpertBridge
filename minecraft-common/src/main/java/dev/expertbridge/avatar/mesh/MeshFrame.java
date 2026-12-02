package dev.expertbridge.avatar.mesh;
import org.joml.*;
/** Snapshot of an already composed upper-bone transform, not an entity pose stack. */
public final class MeshFrame {
    private final Matrix4f position;
    private final Matrix3f normal;
    public MeshFrame(Matrix4fc position, Matrix3fc normal) {
        this.position = new Matrix4f(position); this.normal = new Matrix3f(normal);
    }
    public static MeshFrame identity() { return new MeshFrame(new Matrix4f(), new Matrix3f()); }
    public MeshFrame peek() { return this; }
    /** Apply the frozen transform directly; never exposes its mutable matrix. */
    public Vector3f transformPosition(Vector3f point) { return position.transformPosition(point); }
    public Vector3f transformPosition(float x,float y,float z,Vector3f out) { return position.transformPosition(x,y,z,out); }
    public Vector3f transformNormal(float x,float y,float z,Vector3f out) { return normal.transform(x,y,z,out); }
    public Matrix4fc getPositionMatrix() { return new Matrix4f(position); }
    public Matrix3fc getNormalMatrix() { return new Matrix3f(normal); }
}

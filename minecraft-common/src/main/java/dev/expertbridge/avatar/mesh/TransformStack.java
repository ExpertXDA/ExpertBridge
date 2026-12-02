package dev.expertbridge.avatar.mesh;
import java.util.ArrayDeque;
import org.joml.*;
/** Renderer-independent transform composition. Entries are immutable snapshots. */
public final class TransformStack {
 private final ArrayDeque<MeshFrame> stack=new ArrayDeque<>();
 public TransformStack(MeshFrame frame) { stack.push(frame); }
 public void push(){stack.push(stack.peek());}
 public void pop(){if(stack.size()==1)throw new IllegalStateException("Cannot pop root");stack.pop();}
 public MeshFrame peek(){return stack.peek();}
 public int depth(){return stack.size();}
 public void translate(float x,float y,float z){MeshFrame f=stack.pop();stack.push(new MeshFrame(new Matrix4f(f.getPositionMatrix()).translate(x,y,z),f.getNormalMatrix()));}
 public void multiply(Quaternionfc q){MeshFrame f=stack.pop();stack.push(new MeshFrame(new Matrix4f(f.getPositionMatrix()).rotate(q),new Matrix3f(f.getNormalMatrix()).rotate(q)));}
}

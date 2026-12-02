package dev.expertbridge.client;
import dev.expertbridge.avatar.contact.*;
import dev.expertbridge.avatar.mesh.MeshBuffer;
import org.joml.Matrix4fc;
import org.joml.Vector3dc;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.avatar.model.NpcBone;
import java.util.LinkedHashMap;
import java.util.Map;
/** Explicit bridge from one completed canonical frame into the local contact solver.
 * No world lookup, clock sampling, extra rig, or renderer mutation. */
public final class ClientAvatarContactFrame {
 private ClientAvatarContactFrame(){}
 public static ContactActor actor(ClientDeformableAvatarFrame frame,Map<String,BoneTransform> authoredPose,Vector3dc position,float yaw,boolean slim){
  var pose=frame.body().pose();return new ContactActor(authoredPose,position,yaw,slim,pose.neutralShoulder(false).getPositionMatrix(),pose.neutralShoulder(true).getPositionMatrix());
 }
 public static Map<String,Matrix4fc> bones(ClientDeformableAvatarFrame frame){
  var result=new LinkedHashMap<String,Matrix4fc>();var body=frame.body();
  String[] order={"head","chest","body","right_arm","right_forearm","left_arm","left_forearm","right_leg","right_shin","left_leg","left_shin"};
  for(String id:order)for(NpcBone bone:NpcBone.values())if(bone.id.equals(id))result.put(id,body.pose().frame(bone).getPositionMatrix());
  result.put("right_breast",body.rightBreast().getPositionMatrix());result.put("left_breast",body.leftBreast().getPositionMatrix());return result;
 }
 /** World matrix excludes origin, exactly as the original SceneTouchSurface. */
 public static SceneTouchSurface surface(ClientDeformableAvatarFrame frame,Matrix4fc world,MeshBuffer rightVolume,MeshBuffer leftVolume,int vertexBudget){
  var bones=bones(frame);boolean volumes=rightVolume!=null&&leftVolume!=null&&!rightVolume.vertices().isEmpty()&&!leftVolume.vertices().isEmpty();
  if(!volumes)return new SceneTouchSurface(frame.surface(),world,bones);
  var r=new SurfaceSnapshot(vertexBudget);r.append(rightVolume);var l=new SurfaceSnapshot(vertexBudget);l.append(leftVolume);
  return new SceneTouchSurface(frame.surface(),world,bones,new SurfaceSnapshot[]{r,l},new Matrix4fc[]{bones.get("right_breast"),bones.get("left_breast")});
 }
 public static ContactGuards guards(ClientDeformableAvatarFrame frame,float armWidth,float armDepth){return new ContactGuards(bones(frame),armWidth,armDepth);}
}

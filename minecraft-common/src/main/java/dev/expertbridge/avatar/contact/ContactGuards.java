package dev.expertbridge.avatar.contact;
import java.util.Map;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import dev.expertbridge.avatar.physics.SurfaceDent;
/** Same-frame joint rings, identical to SharedBodyModel.protectStrokeJoints equations. */
public final class ContactGuards {
 private final Vector3f[][] rings=new Vector3f[4][8];
 public ContactGuards(Map<String,? extends Matrix4fc> bones,float armWidth,float armDepth){
  ContactChecks.range(armWidth,.01f,32);ContactChecks.range(armDepth,.01f,32);
  String[] upper={"right_arm","left_arm","right_leg","left_leg"},lower={"right_forearm","left_forearm","right_shin","left_shin"};
  for(int joint=0;joint<4;joint++){
   boolean arm=joint<2;float width=arm?armWidth:4,depth=arm?armDepth:4;
   float left=(arm?(joint==0?1-width:-1):-2)-.25f,right=left+width+.5f,front=-depth*.5f-.25f,back=-front;
   for(int half=0;half<2;half++){
    Matrix4fc matrix=bones.get(half==0?upper[joint]:lower[joint]);ContactChecks.matrix(matrix);float y=half==0?(arm?4:6)/16f:0;
    for(int i=0;i<4;i++){Vector3f p=new Vector3f((i<2?left:right)/16,y,(i%2==0?front:back)/16);matrix.transformPosition(p);rings[joint][half*4+i]=p;}
   }
  }
 }
 public void apply(SurfaceDent dent){dent.clearGuards();for(Vector3f[] ring:rings)dent.guardRings(ring);}
}

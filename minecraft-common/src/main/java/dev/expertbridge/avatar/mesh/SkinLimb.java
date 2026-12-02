package dev.expertbridge.avatar.mesh;
/** Active AvatarRig/SharedBodyModel skin layout. Body-shape depth remains a caller input. */
public enum SkinLimb {
 RIGHT_ARM(true,true,40,16,40,32), LEFT_ARM(true,false,32,48,48,48),
 RIGHT_LEG(false,true,0,16,0,32), LEFT_LEG(false,false,16,48,0,48);
 private final boolean arm,right;
 private final int u,v,outerU,outerV;
 SkinLimb(boolean arm,boolean right,int u,int v,int outerU,int outerV) {
  this.arm=arm;this.right=right;this.u=u;this.v=v;this.outerU=outerU;this.outerV=outerV;
 }
 public void render(MeshFrame frame,VertexSink sink,BonePose lower,boolean slim,float armDepth,boolean outer,int light,int overlay,int color) {
  float w=arm?(slim?3:4):4;
  float x=arm?(right?1-w:-1):-2;
  ContinuousLimbMesh.render(frame,sink,lower,x,w,arm?armDepth:4,arm?-2:0,w,
   outer?outerU:u,outer?outerV:v,outer?0.25F:0,light,overlay,color);
 }
}

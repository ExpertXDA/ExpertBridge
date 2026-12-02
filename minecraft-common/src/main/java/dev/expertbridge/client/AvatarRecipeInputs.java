package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.HairSettingsInput;
import dev.expertbridge.avatar.model.*;
import static dev.expertbridge.api.Avatars.Parameter.*;
/** Explicit declarative recipe import; no renderer, sampler, or scene clock lives here. */
public final class AvatarRecipeInputs {
 private AvatarRecipeInputs(){}
 private static float f(Avatars.HumanoidRecipe r,Avatars.Parameter p){return (float)r.value(p);}
 public static ImportedHumanoidProfile.Settings settings(Avatars.HumanoidRecipe r,boolean slim){
  ModelShapeData s=new ModelShapeData();s.torsoWidth=f(r,TORSO_WIDTH);s.waistWidth=f(r,WAIST_WIDTH);s.hipWidth=f(r,HIP_WIDTH);s.armDepth=f(r,ARM_DEPTH);s.armPivotHeight=f(r,ARM_PIVOT_HEIGHT);s.headWidth=f(r,HEAD_WIDTH);s.headHeight=f(r,HEAD_HEIGHT);s.headDepth=f(r,HEAD_DEPTH);s.shapeSecondLayer=r.enabled(SHAPE_OUTER);
  BreastData b=new BreastData();b.enabled=r.enabled(BREAST_ENABLED);b.size=f(r,BREAST_SIZE);b.separation=f(r,BREAST_SEPARATION);b.height=f(r,BREAST_HEIGHT);b.depth=f(r,BREAST_DEPTH);b.rotation=f(r,BREAST_ROTATION);b.physics=r.enabled(BREAST_PHYSICS);b.dualPhysics=r.enabled(BREAST_DUAL);b.bounce=f(r,BREAST_BOUNCE);b.jacket=r.enabled(BREAST_JACKET);b.pixelVolume=r.enabled(BREAST_PIXELS);b.volumeMask=r.volumeMask();b.volumePixels=r.volumePixels();b.volumePixelsScale=r.volumeScale();b.leftPitch=f(r,LEFT_PITCH);b.leftYaw=f(r,LEFT_YAW);b.leftRoll=f(r,LEFT_ROLL);b.rightPitch=f(r,RIGHT_PITCH);b.rightYaw=f(r,RIGHT_YAW);b.rightRoll=f(r,RIGHT_ROLL);
  return new ImportedHumanoidProfile.Settings(slim,b,s,RootPivot.valueOf(r.rootAnchor().name()),f(r,PIVOT_X),f(r,PIVOT_Y),f(r,PIVOT_Z));
 }
 public static HairSettingsInput hair(Avatars.HumanoidRecipe r){return new HairSettingsInput(f(r,HAIR_AXIS),f(r,HAIR_MOTION),f(r,HAIR_ANGLE),(int)r.value(HAIR_BONES));}
}

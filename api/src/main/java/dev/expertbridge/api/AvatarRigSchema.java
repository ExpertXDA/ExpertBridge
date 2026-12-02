package dev.expertbridge.api;
import java.util.*;
import static dev.expertbridge.api.Animations.*;
/** Registered segmented profile channels. Item and expression metadata do not imply visible passes. */
public final class AvatarRigSchema {
 private AvatarRigSchema(){}
 public static final ActionId ID=new ActionId("expertbridge:segmented_humanoid");
 public static final int VERSION=1;
 public static final Set<String> BONES=Set.of("root","body","chest","head","right_arm","right_forearm","left_arm","left_forearm","right_leg","right_shin","left_leg","left_shin");
 public static final Set<String> CHANNELS=Set.of("rx","ry","rz","shiftX","height","shiftZ");
 public static final Set<String> FACE=Set.of("left","right","x","y","headYaw","headPitch","headEntry","aimHead","facialKey","manualMouth","active","open","smile","brow","squint");
 public static Rig rig(){
  String[][] hierarchy={{"root",null},{"body","root"},{"chest","body"},{"head","chest"},{"right_arm","chest"},{"right_forearm","right_arm"},{"left_arm","chest"},{"left_forearm","left_arm"},{"right_leg","root"},{"right_shin","right_leg"},{"left_leg","root"},{"left_shin","left_leg"}};
  var bones=new ArrayList<Bone>();for(var p:hierarchy)bones.add(new Bone(p[0],p[1],new Transform(null,null,null,null,null),EnumSet.allOf(Channel.class)));
  return new Rig(ID,VERSION,bones);
 }
 public static ScalarUnit unit(String target){
  String[] p=target.split("\\.");
  if(target.equals("constraint.age"))return ScalarUnit.UNITLESS;
  if(target.equals("peer.authoredBase"))return ScalarUnit.UNITLESS;
  if(target.equals("transition.entryWeight"))return ScalarUnit.UNITLESS;
  if((target.equals("camera.offsetWeight")||target.equals("camera.fovWeight")))return ScalarUnit.UNITLESS;
  if(p.length==3&&p[0].equals("glyph")&&p[1].matches("[0-9]{1,2}")&&Integer.parseInt(p[1])<AttachedText.MAX_GLYPHS)return switch(p[2]){case "x","y","size"->ScalarUnit.BLOCKS;case "alpha","red","green","blue"->ScalarUnit.UNITLESS;default->throw unknown(target);};
  if(p.length==3&&p[0].equals("bone")&&BONES.contains(p[1])&&CHANNELS.contains(p[2]))return p[2].startsWith("r")?ScalarUnit.DEGREES:ScalarUnit.PIXELS;
  if(p.length==2&&p[0].equals("face")&&FACE.contains(p[1]))return p[1].equals("headYaw")||p[1].equals("headPitch")?ScalarUnit.DEGREES:ScalarUnit.UNITLESS;
  if(p.length==2&&p[0].equals("root-motion"))return switch(p[1]){case "x","y","z"->ScalarUnit.BLOCKS;case "yaw"->ScalarUnit.DEGREES;case "groundOffset"->ScalarUnit.PIXELS;case "leadPlayer"->ScalarUnit.UNITLESS;default->throw unknown(target);};
  if(p.length==2&&p[0].equals("transition"))return switch(p[1]){case "worldX","worldY","worldZ","groundY"->ScalarUnit.BLOCKS;case "yaw"->ScalarUnit.DEGREES;case "scale","grounding"->ScalarUnit.UNITLESS;default->throw unknown(target);};
  if(p.length==3&&p[0].equals("item")){
   if(p[2].equals("id")&&Set.of("main","off","head","helmet","chest","legs","boots").contains(p[1]))return ScalarUnit.UNITLESS;
   if(Set.of("main","off","head").contains(p[1]))return switch(p[2]){case "rx","ry","rz"->ScalarUnit.DEGREES;case "ox","oy","oz"->ScalarUnit.PIXELS;case "scale","hidden","attachment"->ScalarUnit.UNITLESS;default->throw unknown(target);};
  }
  throw unknown(target);
 }
 private static IllegalArgumentException unknown(String t){return new IllegalArgumentException("Unregistered segmented-avatar scalar: "+t);}
 public static boolean isDiscrete(String t){unit(t);return Set.of("peer.authoredBase","face.aimHead","face.facialKey","face.manualMouth","face.active","root-motion.leadPlayer","transition.grounding").contains(t)||t.startsWith("item.")&&(t.endsWith(".id")||t.endsWith(".attachment")||t.endsWith(".hidden"));}
 public static void validateValue(String t,double value){
  if(t.equals("peer.authoredBase")&&value!=0&&value!=1)throw new IllegalArgumentException("Peer base selection");
  unit(t);if((t.equals("transition.entryWeight")||t.equals("camera.offsetWeight")||t.equals("camera.fovWeight"))&&(value<0||value>1))throw new IllegalArgumentException("Scene/camera weight");if(!Double.isFinite(value)||Math.abs(value)>scalarLimit(unit(t)))throw new IllegalArgumentException("Avatar scalar bounds: "+t);
  if(t.startsWith("glyph.")){String field=t.substring(t.lastIndexOf('.')+1);double min=field.equals("x")||field.equals("y")?-4:0,max=switch(field){case "x","y"->4;case "size"->.25;case "alpha"->1;case "red","green","blue"->255;default->throw unknown(t);};if(value<min||value>max)throw new IllegalArgumentException("Glyph scalar bounds");}
  if(isDiscrete(t)){
   if(value!=Math.rint(value)||value<0)throw new IllegalArgumentException("Avatar discrete integer: "+t);
   boolean symbol=t.endsWith(".id")||t.endsWith(".attachment");if(value>(symbol?65535:1))throw new IllegalArgumentException("Avatar discrete bounds: "+t);
  }
 }
 /** Raw binary32 is registered only on segmented bone channels; profile admission is separate. */
 public static void validateBinary32(String target,ScalarUnit supplied){
  String[] path=target.split("\\.");
  if(path.length!=3||!path[0].equals("bone")||!BONES.contains(path[1])||!CHANNELS.contains(path[2])||supplied!=unit(target))throw new IllegalArgumentException("Avatar binary32 contract: "+target);
 }
 public static void validate(ScalarPose pose){pose.binary32().forEach((target,value)->validateBinary32(target,value.unit()));for(var e:pose.values().entrySet()){var v=e.getValue();if(v.unit()!=unit(e.getKey())||isDiscrete(e.getKey())&&v.interpolation()!=CurveInterpolation.STEP)throw new IllegalArgumentException("Avatar scalar contract: "+e.getKey());validateValue(e.getKey(),v.value());}}
 public static void validate(Clip clip){
  if(!clip.rig().equals(rig()))throw new IllegalArgumentException("Wrong segmented-avatar rig contract");
  if(clip.scalarProgram()!=null)for(var out:clip.scalarProgram().outputs()){if(out.unit()!=unit(out.target()))throw new IllegalArgumentException("Avatar expression units: "+out.target());if(out.type()==ValueType.BINARY32_DATA)validateBinary32(out.target(),out.unit());}
  for(ScalarTrack t:clip.scalarTracks()){
   if(t.unit()!=unit(t.target())||isDiscrete(t.target())&&t.interpolation()!=CurveInterpolation.STEP)throw new IllegalArgumentException("Avatar scalar contract: "+t.target());
   for(ScalarKey key:t.keys())validateValue(t.target(),key.value());
  }
 }
}

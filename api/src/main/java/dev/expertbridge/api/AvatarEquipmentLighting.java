package dev.expertbridge.api;
import java.util.*;
/** Deliberate profile selection; never rewrite a registered profile hash. */
public final class AvatarEquipmentLighting {
 private AvatarEquipmentLighting(){}
 public static boolean requiresExtension(Avatars.Profile p){return p.humanoid()!=null&&p.humanoid().parameters().containsKey(Avatars.Parameter.EQUIPMENT_STORED_NORMAL_LIGHTING);}
 public static boolean enabled(Avatars.Profile p){return p!=null&&p.humanoid()!=null&&p.humanoid().enabled(Avatars.Parameter.EQUIPMENT_STORED_NORMAL_LIGHTING);}
 public static Avatars.Profile nativeFallback(Avatars.Profile p){return select(p,false);}
 public static Avatars.Profile select(Avatars.Profile p,boolean declaredSupport){
  Objects.requireNonNull(p);if(p.humanoid()==null){if(declaredSupport)throw new IllegalArgumentException("Equipment lighting requires a humanoid model");return p;}
  var h=p.humanoid();var values=new EnumMap<Avatars.Parameter,Double>(Avatars.Parameter.class);values.putAll(h.parameters());
  if(declaredSupport)values.put(Avatars.Parameter.EQUIPMENT_STORED_NORMAL_LIGHTING,1d);else values.remove(Avatars.Parameter.EQUIPMENT_STORED_NORMAL_LIGHTING);
  if(values.equals(h.parameters()))return p;
  return new Avatars.Profile(p.id(),p.mode(),p.required(),p.passes(),new Avatars.HumanoidRecipe(values,h.rootAnchor(),h.volumeMask(),h.volumePixels(),h.volumeScale()),p.glyphs());
 }
}

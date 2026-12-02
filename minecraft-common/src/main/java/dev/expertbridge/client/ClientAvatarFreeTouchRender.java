package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.FreeTouchWire;
import dev.expertbridge.avatar.freetouch.ProgrammedReaction;
import dev.expertbridge.avatar.model.BoneTransform;
import java.util.*;
import java.util.function.Predicate;
/** Bounded target-scoped reaction history. Observer grants render identically; never send input. */
public final class ClientAvatarFreeTouchRender {
 private static final class Slot {
  AvatarFreeTouches.Grant grant;final ProgrammedReaction reaction=new ProgrammedReaction();long generation=-1;double received,released=Double.NaN;Contribution sampled;Runnable retire=()->{};int version;long visualRevision;MutableHumanoidAppearance appearance;FreeTouchWire.TailAppearance pending;Avatars.Profile rawProfile,effectiveProfile;
  Slot(AvatarFreeTouches.Grant grant){this.grant=grant;}
 }
 public static final class Contribution {
  private final ProgrammedReaction.Frame frame;private final Slot owner;private final AvatarFreeTouches.State facing;
  private Contribution(ProgrammedReaction.Frame frame,Slot owner,double now){this.frame=frame;this.owner=owner;var state=owner.grant.state();this.facing=Double.isNaN(owner.released)&&dev.expertbridge.core.FreeTouchViewPolicy.fresh(state,owner.received,Math.floor(now))?state:null;}
  public Map<String,BoneTransform> applyBody(Map<String,BoneTransform> base){var pose=new HashMap<>(base);if(facing!=null){var old=base.get("head");var head=new BoneTransform();if(old!=null){head.rx=old.rx;head.ry=old.ry;head.rz=old.rz;head.shiftX=old.shiftX;head.height=old.height;head.shiftZ=old.shiftZ;}head.rx=facing.pitch();head.ry=relative(facing.headYaw(),facing.bodyYaw());pose.put("head",head);}return frame.applyBody(pose);}
  public float bodyYaw(float fallback){return facing==null?fallback:facing.bodyYaw();}
  public ImportedHumanoidProfile.ConfiguredPoseEffect configuredEffect(){return frame::configured;}
 }
 private static final Map<UUID,Slot> slots=new HashMap<>();
 private ClientAvatarFreeTouchRender(){}
 /** Authority/epoch/lease verification belongs to the grant decoder; renew refreshes receipt time without restarting springs. */
 public static boolean accept(AvatarFreeTouches.Grant grant,double worldTick){return accept(grant,worldTick,AvatarFreeTouches.VERSION);}
 public static boolean accept(AvatarFreeTouches.Grant grant,double worldTick,int version){
  if(version!=AvatarFreeTouches.VERSION)return false;
  Slot slot=slots.get(grant.token());
  if(slot!=null&&(grant.revision()<=slot.grant.revision()||grant.state().sequence()<slot.grant.state().sequence()||!sameIdentity(grant,slot.grant)))return false;
  if(slot==null){for(var old:List.copyOf(slots.values()))if(old.grant.target().actor().equals(grant.target().actor())){if(old.grant.target().token().equals(grant.target().token()))old.retire=()->{};stop(old.grant.token());}if(slots.size()>=64){Slot oldest=slots.values().stream().filter(s->!Double.isNaN(s.released)).min(Comparator.comparingDouble(s->s.released)).orElse(null);if(oldest==null)return false;stop(oldest.grant.token());}slot=new Slot(grant);slot.version=version;slots.put(grant.token(),slot);receive(slot,grant,worldTick);}
  else{if(!Double.isNaN(slot.released)||slot.version!=version)return false;receive(slot,grant,worldTick);slot.grant=grant;}return true;
 }
 private static boolean sameIdentity(AvatarFreeTouches.Grant a,AvatarFreeTouches.Grant b){return a.scene().equals(b.scene())&&a.owner().equals(b.owner())&&a.actor().equals(b.actor())&&a.target().equals(b.target());}
 private static void receive(Slot slot,AvatarFreeTouches.Grant grant,double now){slot.received=now;var s=grant.state();if(s.zone()<0){slot.reaction.release(now);return;}
  slot.reaction.receive(grant.scene(),s,grant.settings(),now);
 }
 /** Production sampling belongs to the exact selected target binding, not merely its actor. */
 public static Contribution sample(Avatars.Binding binding,long generation,double worldTick){for(Slot slot:List.copyOf(slots.values()))if(matches(binding,slot.grant.target()))return sample(slot,generation,worldTick);return null;}
 /** Actor-only entry retained for isolated source-math tests, never world-render selection. */
 public static Contribution sample(UUID target,long generation,double worldTick){for(Slot slot:List.copyOf(slots.values()))if(slot.grant.target().actor().equals(target))return sample(slot,generation,worldTick);return null;}
 private static Contribution sample(Slot slot,long generation,double worldTick){
  if(generation==slot.generation)return slot.sampled;
  if(generation<slot.generation){slot.reaction.clear();slot.sampled=null;slot.generation=generation;return null;}
  slot.generation=generation;var frame=slot.reaction.sample(worldTick);if(!Double.isNaN(slot.released)&&frame==null){stop(slot.grant.token());return null;}slot.sampled=frame!=null&&frame.active()?new Contribution(frame,slot,worldTick):null;return slot.sampled;
 }
 private static boolean matches(Avatars.Binding binding,AvatarContacts.BindingRef reference){return reference.token().equals(binding.token())&&reference.actor().equals(binding.actor())&&reference.hash().equals(binding.profileHash())&&binding.revision()>=reference.revision();}
 /** An installed profile is not an activation grant. Only an accepted matching v2 target slot qualifies. */
 public static boolean activates(Avatars.Binding binding){for(Slot slot:slots.values())if(slot.version==AvatarFreeTouches.RELEASE_VERSION&&matches(binding,slot.grant.target()))return true;return false;}
 /** Lease ownership survives inactive intervals. Selection uses only this frame's cached sample. */
 public static boolean visualTail(UUID binding){return slots.values().stream().anyMatch(s->s.grant.target().token().equals(binding)&&!Double.isNaN(s.released));}
 public static boolean foreground(UUID binding,long generation){for(Slot s:slots.values())if(s.grant.target().token().equals(binding)&&!Double.isNaN(s.released))return s.generation!=generation||s.sampled!=null;return true;}
 /** Initiator ordinary pose ends on release; target reaction history may remain visual-only. */
 public static boolean interested(Avatars.Binding binding){return slots.values().stream().anyMatch(s->matches(binding,s.grant.target())||Double.isNaN(s.released)&&matches(binding,s.grant.actor()));}
 /** Actor-only entry retained for isolated source-math tests, never world-render selection. */
 public static boolean interested(UUID target){return slots.values().stream().anyMatch(s->s.grant.target().actor().equals(target)||Double.isNaN(s.released)&&s.grant.actor().actor().equals(target));}
 /** Normal stop preserves the existing springs, but carries no input or camera authority. */
 public static void release(UUID token,double worldTick,Runnable retireVisual){Slot slot=slots.get(token);if(slot==null||!Double.isNaN(slot.released))return;slot.released=worldTick;slot.retire=Objects.requireNonNull(retireVisual);slot.reaction.release(worldTick);if(slot.sampled!=null)slot.sampled=new Contribution(slot.sampled.frame,slot,worldTick);}
 /** Staging cannot release an active slot or change a previously evaluated frame. */
 public static boolean appearance(FreeTouchWire.TailAppearance update,java.util.function.BiConsumer<UUID,Long> applied){
  Slot slot=slots.get(update.token());if(slot==null||slot.version<AvatarFreeTouches.RELEASE_VERSION||!slot.grant.scene().equals(update.scene())||!slot.grant.owner().equals(update.owner())||!slot.grant.target().equals(update.target()))return false;
  if(update.revision()<slot.visualRevision)return false;
  if(update.revision()==slot.visualRevision){if(!update.appearance().equals(slot.appearance))return false;applied.accept(update.token(),update.revision());return true;}
  if(slot.pending!=null&&(update.revision()<slot.pending.revision()||update.revision()==slot.pending.revision()&&!update.appearance().equals(slot.pending.appearance())))return false;
  slot.pending=update;return true;
 }
 /** Existing frame boundary commits only the latest full snapshot, with unchanged springs/clocks. */
 public static void beginFrame(java.util.function.BiConsumer<UUID,Long> applied){for(Slot slot:List.copyOf(slots.values()))if(!Double.isNaN(slot.released)&&slot.pending!=null){var update=slot.pending;slot.pending=null;slot.appearance=update.appearance();slot.rawProfile=slot.effectiveProfile=null;slot.visualRevision=update.revision();applied.accept(slot.grant.token(),slot.visualRevision);}}
 public static Avatars.Profile effective(UUID binding,Avatars.Profile raw){if(raw==null)return null;for(Slot slot:slots.values())if(slot.grant.target().token().equals(binding)&&!Double.isNaN(slot.released)&&slot.appearance!=null){if(slot.rawProfile!=raw){slot.rawProfile=raw;slot.effectiveProfile=slot.appearance.merge(raw);}return slot.effectiveProfile;}return raw;}
 public static boolean released(UUID token){Slot slot=slots.get(token);return slot!=null&&!Double.isNaN(slot.released);}
 public static boolean prospective(UUID token){Slot slot=slots.get(token);return slot!=null&&slot.version>=AvatarFreeTouches.RELEASE_VERSION;}
 /** Hard lifecycle fences never integrate the reaction or extend the release clock. */
 public static void tick(double worldTick,Predicate<AvatarFreeTouches.Grant> valid){for(Slot slot:List.copyOf(slots.values()))if(!valid.test(slot.grant)||!Double.isNaN(slot.released)&&(worldTick<slot.released||worldTick-slot.released>90))stop(slot.grant.token());}
 public static void stop(UUID token){Slot slot=slots.remove(token);if(slot!=null){slot.reaction.clear();slot.retire.run();}}
 public static void reset(){for(UUID token:List.copyOf(slots.keySet()))stop(token);}
 public static void retain(Predicate<AvatarFreeTouches.Grant> valid){for(UUID token:List.copyOf(slots.keySet()))if(!valid.test(slots.get(token).grant))stop(token);}
 static float relative(float head,float body){float angle=(head-body)%360f;if(angle>=180)angle-=360;if(angle< -180)angle+=360;return Math.max(-65,Math.min(65,angle));}
 static int size(){return slots.size();}
 // Includes released reaction tails, not just input-enabled grants.
 static boolean relativeConflict(UUID a,UUID b){for(var slot:slots.values()){var g=slot.grant;if(g.actor().actor().equals(a)||g.target().actor().equals(a)||g.actor().actor().equals(b)||g.target().actor().equals(b))return true;}return false;}
}

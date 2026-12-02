package dev.expertbridge.api;
import java.util.*;
import java.util.function.BooleanSupplier;
/** Bounded captions and relative PCM audio sampled from an already-owned animation timeline. */
public interface SceneMedia {
 int VERSION=3,MAX_CUES=100000,MAX_TEXT=4096,MAX_TEXT_CHARS=524288;
 int MAX_INLINE_CUES=64,MAX_INLINE_TEXT_CHARS=8000;
 /** Inline programs fit one control packet. Larger timelines are prepared once and referenced by digest. */
 static boolean inline(List<Cue> cues){return cues.size()<=MAX_INLINE_CUES&&cues.stream().mapToLong(c->c.value().length()).sum()<=MAX_INLINE_TEXT_CHARS;}
 static List<Cue> validate(List<Cue> cues){cues=List.copyOf(cues);if(cues.isEmpty()||cues.size()>MAX_CUES||cues.stream().mapToLong(c->c.value().length()).sum()>MAX_TEXT_CHARS)throw new IllegalArgumentException("Media timeline bounds");return cues;}
 enum Kind { TEXT,AUDIO }
 record Resource(String namespace,String hash){public Resource{if(namespace==null||!namespace.matches("[a-z0-9_][a-z0-9_.-]{0,63}")||hash==null||!hash.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Media resource identity");}}
 record Cue(Kind kind,int start,int duration,String value,int offset,float volume,int color,int screenY){
  public Cue{Objects.requireNonNull(kind);Objects.requireNonNull(value);if(start<0||start>72000||duration<1||duration>72000||!Float.isFinite(volume)||volume<0||volume>1||color<0||color>0xffffff||value.length()>MAX_TEXT)throw new IllegalArgumentException("Media cue bounds");if(kind==Kind.AUDIO&&!value.matches("[a-z0-9_./-]{1,192}"))throw new IllegalArgumentException("Media audio path");if(kind==Kind.AUDIO&&(value.contains("..")||value.startsWith("/")))throw new IllegalArgumentException("Media audio path");}
  public boolean active(double time){return time>=start&&time<(long)start+duration;}
 }
 record Program(UUID scene,UUID actor,ActorControl.Reference reference,Resource resource,List<Cue> cues,double offsetTicks,long pass,boolean audioEnabled){
  public Program{Objects.requireNonNull(scene);Objects.requireNonNull(actor);Objects.requireNonNull(reference);cues=validate(cues);if(!Double.isFinite(offsetTicks)||Math.abs(offsetTicks)>72000||pass<0)throw new IllegalArgumentException("Media program bounds");if(resource==null&&cues.stream().anyMatch(c->c.kind()==Kind.AUDIO))throw new IllegalArgumentException("Audio resource required");}
 }
 boolean supported(UUID viewer);
 /** Queue a bounded immutable timeline before starting a scene. True only after exact client acknowledgement.
  * Small programs need no separate definition. Repeated requests are idempotent. */
 default boolean prepare(UUID viewer,List<Cue> cues){return supported(viewer)&&inline(validate(cues));}
 UUID start(UUID viewer,ActionId owner,Program program,int leaseMillis,BooleanSupplier authorized);
 boolean update(UUID viewer,UUID token,Program program,int leaseMillis);
 boolean ready(UUID viewer,UUID token);
 void stop(UUID viewer,UUID token);void stopOwner(ActionId owner);
}

package dev.expertbridge.core;
import java.util.Objects;
/** Testable local-identity scoped boolean overrides. Changes observed from another owner terminate this lease. */
public final class LocalActorPhysicsLease<T> {
 public interface Flags<T>{boolean noPhysics(T actor);boolean noGravity(T actor);void noPhysics(T actor,boolean value);void noGravity(T actor,boolean value);}
 private final Flags<T> flags;private long generation;private T actor;private boolean physics,gravity,writtenPhysics,writtenGravity;
 public LocalActorPhysicsLease(Flags<T> flags){this.flags=Objects.requireNonNull(flags);}
 public boolean active(){return actor!=null;}
 public boolean owns(T local){return actor!=null&&actor==local&&flags.noPhysics(local)==writtenPhysics&&flags.noGravity(local)==writtenGravity;}
 public void begin(T local){begin(local,true,true);}
 public void begin(T local,boolean noPhysics,boolean noGravity){if(actor!=null)throw new IllegalStateException("Lease already active");actor=Objects.requireNonNull(local);generation++;physics=flags.noPhysics(local);gravity=flags.noGravity(local);writtenPhysics=noPhysics;writtenGravity=noGravity;flags.noPhysics(local,noPhysics);flags.noGravity(local,noGravity);}
 public void release(T currentLocal){T previous=actor;actor=null;generation++;if(previous!=null&&previous==currentLocal){if(flags.noPhysics(previous)==writtenPhysics)flags.noPhysics(previous,physics);if(flags.noGravity(previous)==writtenGravity)flags.noGravity(previous,gravity);}}
 /** Relinquish before an external/vanilla noPhysics write. Never restore that flag.
  * The caller must perform its original write; this method does not simulate it.
  * Restore gravity only while its last written value still belongs to this lease.
  */
 public void releaseForPhysicsWrite(T currentLocal){T previous=actor;boolean expectedGravity=writtenGravity,originalGravity=gravity;actor=null;long detachedGeneration=++generation;if(previous!=null&&previous==currentLocal&&flags.noGravity(previous)==expectedGravity&&actor==null&&generation==detachedGeneration)flags.noGravity(previous,originalGravity);}}


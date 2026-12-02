package dev.expertbridge.api;
import java.util.*;
/** Exact raw animation sources. animationScene is NOT the interaction/constraint scene UUID. */
public record RelativePresentationSources(UUID animationScene,ActorControl.Reference leader,ActorControl.Reference follower) {
 public RelativePresentationSources {
  Objects.requireNonNull(animationScene);Objects.requireNonNull(leader);Objects.requireNonNull(follower);
  if(leader.target().equals(follower.target())||leader.animationSession().equals(follower.animationSession()))throw new IllegalArgumentException("Distinct relative sources required");
 }
}
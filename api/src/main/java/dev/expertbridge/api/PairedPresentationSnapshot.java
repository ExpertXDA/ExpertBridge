package dev.expertbridge.api;
import java.util.Objects;
/** Both roots observed by the owner in one server update. Timestamp is provenance, never a client clock. */
public record PairedPresentationSnapshot(PointPair roots,long sampledAtMillis) {
 public record PointPair(AvatarConstraints.Point leader,float leaderHeading,AvatarConstraints.Point follower,float followerHeading){
  public PointPair {Objects.requireNonNull(leader);Objects.requireNonNull(follower);for(float h:new float[]{leaderHeading,followerHeading})if(!Float.isFinite(h)||Math.abs(h)>1e9)throw new IllegalArgumentException("Paired heading");}
 }
 public PairedPresentationSnapshot {Objects.requireNonNull(roots);if(sampledAtMillis<0)throw new IllegalArgumentException("Paired timestamp");}
 public boolean matches(AvatarConstraints.State s){return roots.follower().equals(s.follower())&&Float.compare(roots.followerHeading(),s.heading())==0;}
}

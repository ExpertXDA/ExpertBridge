package dev.expertbridge.api;
/** Explicit remote-observer presentation only. No physics, camera, contact, readiness or timeline authority.
 * Consumer MUST compare presented root with current strict root against maxRootOffsetMeters,
 * and reject/reset the whole pair on excess; history alone cannot know that current root. */
public record PeerPresentationPolicy(Mode mode,int minLagMs,int maxLagMs,double maxRootOffsetMeters) {
 public enum Mode { STRICT, OBSERVER_BUFFERED }
 public static final PeerPresentationPolicy STRICT=new PeerPresentationPolicy(Mode.STRICT,0,0,0);
 public PeerPresentationPolicy {java.util.Objects.requireNonNull(mode);if(mode==Mode.STRICT?(minLagMs!=0||maxLagMs!=0||maxRootOffsetMeters!=0):(minLagMs<1||maxLagMs!=minLagMs||maxLagMs>500||!Double.isFinite(maxRootOffsetMeters)||maxRootOffsetMeters<=0||maxRootOffsetMeters>2))throw new IllegalArgumentException("Presentation lag bounds");}
}

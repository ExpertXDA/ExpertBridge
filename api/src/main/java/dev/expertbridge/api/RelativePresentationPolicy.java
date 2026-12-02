package dev.expertbridge.api;
/** Explicit render-only leader-relative smoothing; never changes local control or server physics.
 * No extrapolation or fixed leader delay. Consumer must independently admit the local leader,
 * exact sources, collision/world/input ownership and current strict displacement every frame. */
public record RelativePresentationPolicy(int settleMillis,int maxAgeMillis,double maxRootOffsetMeters) {
 public RelativePresentationPolicy {
  if(settleMillis<1||settleMillis>250||maxAgeMillis<settleMillis||maxAgeMillis>1000||!Double.isFinite(maxRootOffsetMeters)||maxRootOffsetMeters<=0||maxRootOffsetMeters>.75)throw new IllegalArgumentException("Relative presentation bounds");
 }
}
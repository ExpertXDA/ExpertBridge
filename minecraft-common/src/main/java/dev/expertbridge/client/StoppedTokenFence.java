package dev.expertbridge.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded replay fence. Overflow rejects new admissions until untracked stops expire. */
final class StoppedTokenFence {
 private final int capacity;
 private final long retentionMillis;
 private final Map<UUID, Long> stopped = new HashMap<>();
 private long overflowUntil = Long.MIN_VALUE;

 StoppedTokenFence(int capacity, long retentionMillis) {
  if (capacity < 1 || retentionMillis < 1) throw new IllegalArgumentException("Fence bounds");
  this.capacity = capacity;
  this.retentionMillis = retentionMillis;
 }

 void stop(UUID token, long now) {
  if (token == null) throw new NullPointerException("token");
  expire(now);
  long until = now > Long.MAX_VALUE - retentionMillis ? Long.MAX_VALUE : now + retentionMillis;
  if (stopped.containsKey(token) || stopped.size() < capacity) stopped.put(token, until);
  else overflowUntil = Math.max(overflowUntil, until);
 }

 boolean rejects(UUID token, boolean alreadyLive, long now) {
  expire(now);
  return stopped.containsKey(token) || (!alreadyLive && now < overflowUntil);
 }

 void expire(long now) {
  stopped.values().removeIf(until -> until <= now);
  if (overflowUntil <= now) overflowUntil = Long.MIN_VALUE;
 }

 void clear() { stopped.clear(); overflowUntil = Long.MIN_VALUE; }
}

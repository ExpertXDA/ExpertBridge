package dev.expertbridge.client;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StoppedTokenFenceTest {
 @Test void overflowRejectsUntrackedReplayButKeepsOtherLiveSessions() {
  var fence = new StoppedTokenFence(2, 30_000);
  UUID first = UUID.randomUUID(), second = UUID.randomUUID(), overflow = UUID.randomUUID(), other = UUID.randomUUID();
  fence.stop(first, 100); fence.stop(second, 100); fence.stop(overflow, 200);
  assertTrue(fence.rejects(first, false, 201));
  assertTrue(fence.rejects(overflow, false, 201));
  assertTrue(fence.rejects(other, false, 201));
  assertFalse(fence.rejects(other, true, 201));
  assertTrue(fence.rejects(overflow, false, 30_199));
  assertFalse(fence.rejects(overflow, false, 30_200));
 }

 @Test void repeatedStopsExtendTheFenceEvenWhenFull() {
  var fence = new StoppedTokenFence(1, 30_000);
  UUID token = UUID.randomUUID();
  fence.stop(token, 100); fence.stop(token, 200);
  assertTrue(fence.rejects(token, false, 30_100));
  assertFalse(fence.rejects(token, false, 30_200));
 }

 @Test void resetDropsTheOldEpochAndOverflow() {
  var fence = new StoppedTokenFence(1, 30_000);
  UUID token = UUID.randomUUID();
  fence.stop(token, 100); fence.stop(UUID.randomUUID(), 100); fence.clear();
  assertFalse(fence.rejects(token, false, 101));
  assertFalse(fence.rejects(UUID.randomUUID(), false, 101));
 }

 @Test void negativeMonotonicOriginDoesNotBlockNewSessions() {
  var fence = new StoppedTokenFence(1, 30_000);
  assertFalse(fence.rejects(UUID.randomUUID(), false, -100_000));
 }
}

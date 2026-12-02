package dev.expertbridge.core;
import java.util.UUID;import java.util.function.LongConsumer;import java.util.function.Consumer;
/** Owner-thread admission, NOT delivery. False: no callback or seal; caller retains pending work.
 * True: exactly one terminal callback on a later owner drain, never inline; no worker platform callback.
 * Accepted messages for one viewer must be dispatched in admission order, or that viewer's
 * exact session must be retired before a later accepted message can be delivered. */
@FunctionalInterface public interface ProtectedDispatch {boolean submit(UUID viewer,byte[] plaintext,LongConsumer dispatched,Consumer<String> failed);
 default boolean submitCritical(UUID viewer,byte[] plaintext,LongConsumer dispatched,Consumer<String> failed){return submit(viewer,plaintext,dispatched,failed);}
 default boolean submitVisualBatch(UUID viewer,VisualBatchPayload batch,LongConsumer dispatched,Consumer<String> failed,boolean critical){byte[] encoded=batch.encode();return critical?submitCritical(viewer,encoded,dispatched,failed):submit(viewer,encoded,dispatched,failed);}
 @FunctionalInterface interface Retirement { void retire(String reason); }
 /** Capture at producer negotiation; never resolve a replacement session at retirement time. */
 default Retirement captureRetirement(UUID viewer,long negotiatedEpoch){throw new UnsupportedOperationException("Exact retirement unavailable");}
}

package dev.expertbridge.client;
import org.junit.jupiter.api.Test;
/** Actual compiled Live math and ASM clock contract; not receive/lifecycle execution. */
final class PeerControlMonotonicClockTest {
 @Test void bothKindsKeepExistingLiveMath() throws Exception { ActualLiveChecks.main(new String[0]); }
 @Test void compiledClockUsesMonotonicEndpoint() throws Exception { ClockBytecodeChecks.main(new String[0]); }
}

package dev.expertbridge.core;
import org.junit.jupiter.api.Test;
final class ActorControlSourceReadyTest {
 @Test void sourceReadyFences() throws Exception { SourceReadyChecks.main(new String[0]); }
 @Test void delayedCommittedSource() throws Exception { DelayedSourceChecks.main(new String[]{"repaired"}); }
}

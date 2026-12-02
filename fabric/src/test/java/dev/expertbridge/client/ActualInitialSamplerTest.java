package dev.expertbridge.client;
import org.junit.jupiter.api.Test;
/** Invokes the reviewed real sampler checks in the normal Gradle JUnit suite, no native world. */
class ActualInitialSamplerTest { @Test void actualSamplerContract() throws Exception { ActualInitialSamplerChecks.main(new String[0]); } }

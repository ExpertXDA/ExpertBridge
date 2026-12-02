package dev.expertbridge.core;
import org.junit.jupiter.api.Test;
final class LocalActorPhysicsVanillaWriteTest {
 @Test void physicsWriteOwnership(){PhysicsWriteChecks.main(new String[0]);}
 @Test void reentrantGravityAba(){PhysicsWriteABAChecks.main(new String[0]);}
}

package dev.expertbridge.avatar.contact;
import dev.expertbridge.api.*;import dev.expertbridge.avatar.contact.*;import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class ContactHeadProgramTest {
 @Test void contactHasNoImplicitEmotionAndAuthoredAnglesAreExplicit(){var r=new SceneContactReaction();r.expression(4,1,.5f,.2f,.1f);assertEquals(new SceneContactReaction.HeadReaction(0,0,0),r.head(1,42));var p=new ContactHeadProgram(List.of(WorldVisuals.Expr.constant(3),WorldVisuals.Expr.constant(2),WorldVisuals.Expr.constant(1)));var value=r.head(1,42,p);assertEquals(Math.toRadians(3),value.yawRadians(),.000001);assertEquals(Math.toRadians(2),value.pitchRadians(),.000001);assertEquals(Math.toRadians(1),value.rollRadians(),.000001);}
}

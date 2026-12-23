import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Java 21 source launcher. The output is the same validated clip format used on the wire. */
final class AnimationFixtures {
    private static final Transform REST = Transform.rotate(Quaternion.IDENTITY);

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 1) throw new IllegalArgumentException("Output directory required");
        Path out = Path.of(arguments[0]);
        Files.createDirectories(out);
        var clips = List.of(
            humanoid("wave", track("right_arm", bend(.45f,.2f), bend(1.45f,1.12f))),
            humanoid("nod", track("head", REST, rotate(1,0,0,.5f))),
            humanoid("look-independent", track("head", REST, rotate(0,1,0,.55f)),
                track("torso", REST, rotate(0,0,1,-.12f))),
            humanoid("upper-body-walking", track("right_arm", bend(.3f,.15f), bend(1.2f,.75f)),
                track("torso", REST, rotate(0,0,1,.1f))),
            humanoid("elbow-bend", track("right_arm", bend(0,0), bend(0,1.3f))),
            humanoid("full-body-loop", track("root", REST, rotate(0,1,0,.2f)),
                track("torso", REST, rotate(0,0,1,.14f)), track("head", REST, rotate(0,1,0,-.2f)),
                track("right_arm", bend(0,0), bend(.9f,.8f)), track("left_arm", bend(0,0), bend(-.3f,.4f)),
                track("right_leg", bend(0,0), bend(-.25f,.5f)), track("left_leg", bend(0,0), bend(.25f,.35f))),
            humanoid("handoff-offer", track("right_arm", bend(.2f,.1f), bend(1.2f,.4f))),
            humanoid("handoff-receive", track("left_arm", bend(.2f,.1f), bend(1.2f,.5f))),
            customTail());
        var manifest = new ArrayList<String>();
        for (Clip clip : clips) {
            String name = clip.id().value().substring(clip.id().value().indexOf(':') + 1) + ".ebclip";
            byte[] data = AnimationWire.encodeClip(clip);
            Clip decoded = AnimationWire.decodeClip(data);
            if (!decoded.id().equals(clip.id()) || decoded.tracks().size() != clip.tracks().size())
                throw new IllegalStateException("Fixture export did not round trip: " + name);
            Files.write(out.resolve(name), data);
            manifest.add(AnimationWire.hash(data) + "  " + name);
        }
        Files.write(out.resolve("SHA256SUMS.txt"), manifest);
        System.out.println("Validated and exported " + clips.size() + " authored clips");
    }

    private static Clip humanoid(String id, Track... tracks) {
        return new Clip(id(id), Animations.HUMANOID, 1200, List.of(tracks));
    }

    private static Clip customTail() {
        var channels = Set.of(Channel.TRANSLATION, Channel.ROTATION, Channel.SCALE);
        var rig = new Rig(id("tail-rig"), 1, List.of(new Bone("base", null, REST, channels),
            new Bone("tail", "base", new Transform(new Animations.Vector(0,0,-.32f), null, null, null, null), channels)));
        return new Clip(id("custom-tail"), rig, 1200, List.of(
            track("tail", rotate(0,1,0,-.6f), rotate(0,1,0,.6f))));
    }

    private static Track track(String bone, Transform start, Transform middle) {
        return new Track(bone, Interpolation.SMOOTH, List.of(new Key(0,start), new Key(600,middle), new Key(1200,start)));
    }

    private static Transform rotate(float x, float y, float z, float radians) {
        return Transform.rotate(Quaternion.axisAngle(x,y,z,radians));
    }

    private static Transform bend(float pitch, float bend) {
        return new Transform(null, Quaternion.axisAngle(1,0,0,pitch), null, null, bend);
    }

    private static ActionId id(String key) {
        return new ActionId("expertbridgeanimationexample:" + key);
    }
}

package dev.expertbridge.client;
import dev.expertbridge.avatar.mesh.BodyPhysics;
import java.util.*;
/** One actor physics history across native appearance and foreground replacement; previews use isolated IDs. */
final class ClientAvatarDynamics {
 static final class State {final BodyPhysics body=new BodyPhysics();final AvatarHairMotion hair=new AvatarHairMotion();int tick=Integer.MIN_VALUE;}
 private static final Map<UUID,State> states=new LinkedHashMap<>();
 static State get(UUID actor){State state=states.get(actor);if(state==null){if(states.size()>=256)states.remove(states.keySet().iterator().next());state=new State();states.put(actor,state);}return state;}
 static void reset(){states.clear();}
}

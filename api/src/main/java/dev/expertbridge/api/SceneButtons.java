package dev.expertbridge.api;
import java.util.*;import java.util.function.*;
/** Explicit scoped mouse-button capture, authorized independently of rendering and collision. */
public interface SceneButtons {
 int VERSION=1;
 record Capture(String dimension,ActorCollisions.Anchor anchor,int buttons){public Capture{Objects.requireNonNull(anchor);if(dimension==null||dimension.length()>192||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||buttons<1||buttons>255)throw new IllegalArgumentException("Button capture");}}
 record Input(UUID viewer,ActionId owner,UUID scene,UUID token,int button,boolean pressed){}
 boolean supported(UUID viewer);UUID start(UUID viewer,ActionId owner,UUID scene,Capture capture,int leaseMillis,BooleanSupplier liveParticipantConsent);boolean renew(UUID viewer,UUID token,Capture capture,int leaseMillis);boolean ready(UUID viewer,UUID token);void stop(UUID viewer,UUID token);void stopOwner(ActionId owner);Subscription onInput(Consumer<Input> listener);
}

package dev.expertbridge.api;
import java.util.*;import java.util.function.BooleanSupplier;
/** Explicit, leased entity-push filtering. Never changes block collision or entity physics flags. */
public interface ActorCollisions {
 int VERSION=1;enum Policy { PAIR_ONLY, ALL_ENTITIES }
 record Anchor(UUID token,UUID actor,String hash,long revision){public Anchor{Objects.requireNonNull(token);Objects.requireNonNull(actor);if(hash==null||!hash.matches("[a-f0-9]{64}")||revision<1)throw new IllegalArgumentException("Collision anchor");}public Anchor(Avatars.Binding b){this(b.token(),b.actor(),b.profileHash(),b.revision());}}
 record Rule(String dimension,Policy policy,Anchor first,Anchor second,UUID peer){
  public Rule(String dimension,Policy policy,Anchor first,Anchor second){this(dimension,policy,first,second,second==null?null:second.actor());}
  public Rule{Objects.requireNonNull(policy);Objects.requireNonNull(first);if(dimension==null||dimension.length()>192||!dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||policy==Policy.PAIR_ONLY&&(peer==null||first.actor().equals(peer)||second!=null&&!second.actor().equals(peer))||policy==Policy.ALL_ENTITIES&&(second!=null||peer!=null))throw new IllegalArgumentException("Collision rule");}}

 boolean supported(UUID viewer);UUID start(UUID viewer,ActionId owner,UUID scene,Rule rule,int leaseMillis,BooleanSupplier authorized);boolean renew(UUID viewer,UUID token,Rule rule,int leaseMillis);boolean ready(UUID viewer,UUID token);void stop(UUID viewer,UUID token);void stopOwner(ActionId owner);
}
